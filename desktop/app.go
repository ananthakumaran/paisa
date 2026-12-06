package main

import (
	"context"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"strings"

	"github.com/ananthakumaran/paisa/internal/config"
	"github.com/wailsapp/wails/v2/pkg/runtime"
	"gopkg.in/yaml.v3"
	"gorm.io/gorm"

	"github.com/ananthakumaran/paisa/cmd"
	"github.com/ananthakumaran/paisa/internal/model"
	"github.com/ananthakumaran/paisa/internal/utils"
	log "github.com/sirupsen/logrus"
)

// App struct
type App struct {
	ctx context.Context
	db  gorm.DB
}

// NewApp creates a new App application struct
func NewApp() *App {
	return &App{}
}

// startup is called when the app starts. The context is saved
// so we can call the runtime methods
func (a *App) startup(ctx context.Context) {
	a.ctx = ctx
	dataDirectory, err := config.LoadDataDirectoryPreference()
	if err != nil {
		log.Fatal("Failed to read the Paisa data directory setting: ", err)
	}
	if dataDirectory != "" {
		if err := os.Setenv("PAISA_DATA_DIR", dataDirectory); err != nil {
			log.Fatal("Failed to set the Paisa data directory: ", err)
		}
	} else if err := os.Unsetenv("PAISA_DATA_DIR"); err != nil {
		log.Fatal("Failed to clear the Paisa data directory setting: ", err)
	}
	cmd.InitConfig()
	runtime.WindowMaximise(ctx)

	db, err := utils.OpenDB()
	if err != nil {
		log.Fatal(err)
	}

	model.AutoMigrate(db)

	a.db = *db
}

func (a *App) GetDataDirectory() string {
	return config.GetConfigDir()
}

func (a *App) ChooseDataDirectory() (string, error) {
	directory, err := runtime.OpenDirectoryDialog(a.ctx, runtime.OpenDialogOptions{
		Title:                "Choose Paisa data directory",
		DefaultDirectory:     config.GetConfigDir(),
		CanCreateDirectories: true,
	})
	if err != nil {
		return "", fmt.Errorf("choose data directory: %w", err)
	}
	if directory == "" {
		return "", nil
	}
	if err := a.changeDataDirectory(directory); err != nil {
		return "", err
	}
	return config.GetConfigDir(), nil
}

func (a *App) changeDataDirectory(directory string) error {
	directory, err := filepath.Abs(directory)
	if err != nil {
		return fmt.Errorf("resolve selected data directory: %w", err)
	}
	info, err := os.Stat(directory)
	if err != nil {
		return fmt.Errorf("selected data directory %q is unavailable: %w", directory, err)
	}
	if !info.IsDir() {
		return fmt.Errorf("selected data directory %q is not a folder", directory)
	}

	probe, err := os.CreateTemp(directory, ".paisa-write-check-*")
	if err != nil {
		return fmt.Errorf("selected data directory %q is not writable: %w", directory, err)
	}
	probePath := probe.Name()
	if err := probe.Close(); err != nil {
		_ = os.Remove(probePath)
		return fmt.Errorf("check selected data directory %q: %w", directory, err)
	}
	if err := os.Remove(probePath); err != nil {
		return fmt.Errorf("check selected data directory %q: %w", directory, err)
	}

	currentDirectory := config.GetConfigDir()
	currentInfo, err := os.Stat(currentDirectory)
	if err != nil {
		return fmt.Errorf("current data directory %q is unavailable: %w", currentDirectory, err)
	}
	if os.SameFile(currentInfo, info) {
		if err := config.SaveDataDirectoryPreference(directory); err != nil {
			return err
		}
		return nil
	}

	targetConfigPath := filepath.Join(directory, "paisa.yaml")
	var nextConfig config.Config
	var migration *dataMigration
	targetConfigInfo, err := os.Stat(targetConfigPath)
	switch {
	case err == nil:
		if !targetConfigInfo.Mode().IsRegular() {
			return fmt.Errorf("%q is not a regular config file", targetConfigPath)
		}
		content, err := os.ReadFile(targetConfigPath)
		if err != nil {
			return fmt.Errorf("read config in selected data directory: %w", err)
		}
		nextConfig, err = config.ParseConfig(content)
		if err != nil {
			return fmt.Errorf("selected data directory has an invalid paisa.yaml: %w", err)
		}
		if err := validateDataDirectoryConfig(directory, nextConfig); err != nil {
			return err
		}
	case os.IsNotExist(err):
		nextConfig = config.GetConfig()
		journalPath := config.GetJournalPath()
		databasePath := config.GetDBPath()
		journalName := filepath.Base(journalPath)
		databaseName := filepath.Base(databasePath)
		if journalName == "" || databaseName == "" || journalName == "paisa.yaml" || databaseName == "paisa.yaml" || journalName == databaseName {
			return fmt.Errorf("the current journal and database filenames cannot be moved into a data directory")
		}
		nextConfig.JournalPath = journalName
		nextConfig.DBPath = databaseName
		if nextConfig.SheetsDirectory != "" && !filepath.IsAbs(nextConfig.SheetsDirectory) {
			nextConfig.SheetsDirectory = filepath.Join(currentDirectory, nextConfig.SheetsDirectory)
		}
		configContent, err := yaml.Marshal(nextConfig)
		if err != nil {
			return fmt.Errorf("prepare config for selected data directory: %w", err)
		}
		configInfo, err := os.Stat(config.GetConfigPath())
		if err != nil {
			return fmt.Errorf("read current config file metadata: %w", err)
		}
		migration = &dataMigration{
			configContent: configContent,
			configMode:    configInfo.Mode().Perm(),
			journalPath:   journalPath,
			databasePath:  databasePath,
			journalName:   journalName,
			databaseName:  databaseName,
		}
	case err != nil:
		return fmt.Errorf("inspect selected data directory: %w", err)
	}

	if err := closeDatabase(&a.db); err != nil {
		return fmt.Errorf("close current database: %w", err)
	}

	oldConfigPath := config.GetConfigPath()
	restore := func(cause error) error {
		if err := config.LoadConfigAt(oldConfigPath); err != nil {
			return fmt.Errorf("%w; could not restore the previous config: %v", cause, err)
		}
		database, err := utils.OpenDB()
		if err != nil {
			return fmt.Errorf("%w; could not reopen the previous database: %v", cause, err)
		}
		model.AutoMigrate(database)
		a.db = *database
		return cause
	}

	if migration != nil {
		if err := migrateDataFiles(directory, *migration); err != nil {
			return restore(err)
		}
	}
	if err := config.LoadConfigAt(targetConfigPath); err != nil {
		return restore(fmt.Errorf("load config from selected data directory: %w", err))
	}
	database, err := utils.OpenDB()
	if err != nil {
		return restore(fmt.Errorf("open database in selected data directory: %w", err))
	}
	model.AutoMigrate(database)
	if err := config.SaveDataDirectoryPreference(directory); err != nil {
		_ = closeDatabase(database)
		return restore(err)
	}
	a.db = *database
	return nil
}

type dataMigration struct {
	configContent []byte
	configMode    os.FileMode
	journalPath   string
	databasePath  string
	journalName   string
	databaseName  string
}

func validateDataDirectoryConfig(directory string, current config.Config) error {
	journalPath := resolveDataPath(directory, current.JournalPath)
	databasePath := resolveDataPath(directory, current.DBPath)
	if !isWithinDirectory(directory, journalPath) || !isWithinDirectory(directory, databasePath) {
		return fmt.Errorf("the selected folder's paisa.yaml must keep the journal and database inside %q", directory)
	}
	journalInfo, err := os.Stat(journalPath)
	if err != nil {
		return fmt.Errorf("journal in selected data directory is unavailable: %w", err)
	}
	if !journalInfo.Mode().IsRegular() {
		return fmt.Errorf("journal in selected data directory %q is not a regular file", journalPath)
	}
	if err := os.MkdirAll(filepath.Dir(databasePath), 0750); err != nil {
		return fmt.Errorf("prepare database folder in selected data directory: %w", err)
	}
	return nil
}

func resolveDataPath(directory, path string) string {
	if filepath.IsAbs(path) {
		return filepath.Clean(path)
	}
	return filepath.Clean(filepath.Join(directory, path))
}

func isWithinDirectory(directory, path string) bool {
	relative, err := filepath.Rel(directory, path)
	return err == nil && relative != ".." && !strings.HasPrefix(relative, ".."+string(filepath.Separator)) && !filepath.IsAbs(relative)
}

func closeDatabase(database *gorm.DB) error {
	sqlDatabase, err := database.DB()
	if err != nil {
		return err
	}
	return sqlDatabase.Close()
}

func migrateDataFiles(directory string, migration dataMigration) error {
	journalInfo, err := os.Stat(migration.journalPath)
	if err != nil {
		return fmt.Errorf("current journal %q is unavailable: %w", migration.journalPath, err)
	}
	databaseInfo, err := os.Stat(migration.databasePath)
	if err != nil {
		return fmt.Errorf("current database %q is unavailable: %w", migration.databasePath, err)
	}

	for _, name := range []string{"paisa.yaml", migration.journalName, migration.databaseName, migration.databaseName + "-wal"} {
		if _, err := os.Lstat(filepath.Join(directory, name)); err == nil {
			return fmt.Errorf("selected data directory already contains %q; choose an empty folder or one with its own paisa.yaml", name)
		} else if !os.IsNotExist(err) {
			return fmt.Errorf("inspect %q in selected data directory: %w", name, err)
		}
	}

	files := []struct {
		name   string
		mode   os.FileMode
		data   []byte
		source string
	}{
		{name: migration.journalName, mode: journalInfo.Mode().Perm(), source: migration.journalPath},
		{name: migration.databaseName, mode: databaseInfo.Mode().Perm(), source: migration.databasePath},
		{name: "paisa.yaml", mode: migration.configMode, data: migration.configContent},
	}
	walPath := migration.databasePath + "-wal"
	if walInfo, err := os.Stat(walPath); err == nil {
		files = append(files, struct {
			name   string
			mode   os.FileMode
			data   []byte
			source string
		}{name: migration.databaseName + "-wal", mode: walInfo.Mode().Perm(), source: walPath})
	} else if !os.IsNotExist(err) {
		return fmt.Errorf("inspect current database journal: %w", err)
	}

	created := make([]string, 0, len(files))
	cleanup := func() {
		for _, path := range created {
			_ = os.Remove(path)
		}
	}
	for _, file := range files {
		destination := filepath.Join(directory, file.name)
		output, err := os.OpenFile(destination, os.O_WRONLY|os.O_CREATE|os.O_EXCL, file.mode)
		if err != nil {
			cleanup()
			return fmt.Errorf("create %q in selected data directory: %w", file.name, err)
		}
		created = append(created, destination)
		if len(file.data) > 0 {
			_, err = output.Write(file.data)
		} else {
			var input *os.File
			input, err = os.Open(file.source)
			if err == nil {
				_, err = io.Copy(output, input)
				closeErr := input.Close()
				if err == nil {
					err = closeErr
				}
			}
		}
		if err == nil {
			err = output.Sync()
		}
		closeErr := output.Close()
		if err == nil {
			err = closeErr
		}
		if err != nil {
			cleanup()
			return fmt.Errorf("copy %q into selected data directory: %w", file.name, err)
		}
	}
	return nil
}
