package cmd

import (
	"fmt"
	"io"
	"os"
	"path"
	"path/filepath"
	"runtime"
	"strings"

	"github.com/adrg/xdg"
	"github.com/ananthakumaran/paisa/internal/config"
	"github.com/ananthakumaran/paisa/internal/generator"
	"github.com/ananthakumaran/paisa/internal/utils"
	"github.com/samber/lo"
	log "github.com/sirupsen/logrus"
	"github.com/snowzach/rotatefilehook"
	"github.com/spf13/cobra"
)

var configFile string
var now string

var rootCmd = &cobra.Command{
	Use:   "paisa",
	Short: "Personal finance manager",
}

func Execute() {
	err := rootCmd.Execute()
	if err != nil {
		log.Fatal(err)
	}
}

func init() {
	cobra.OnInitialize(Initialize)
	rootCmd.PersistentFlags().StringVar(&configFile, "config", "", "config file (default is ./paisa.yaml)")
	rootCmd.PersistentFlags().StringVar(&now, "now", "", "set the current date (default is today)")
}

func Initialize() {
	InitLogger(false, nil)
	if now != "" {
		utils.SetNow(now)
	}
	currentCommand, _, _ := rootCmd.Find(os.Args[1:])

	if !lo.Contains([]string{"serve", "update"}, currentCommand.Name()) {
		return
	}

	InitConfig()

}

func InitLogger(desktop bool, hook log.Hook) {
	formatter := log.TextFormatter{
		DisableTimestamp: true,
		ForceColors:      !desktop,
		DisableColors:    desktop,
		PadLevelText:     true,
	}
	if os.Getenv("PAISA_DEBUG") == "true" {
		log.SetReportCaller(true)
		log.SetLevel(log.DebugLevel)
		formatter.CallerPrettyfier = func(f *runtime.Frame) (string, string) {
			s := strings.Split(f.Function, ".")
			funcName := s[len(s)-1]
			return funcName, fmt.Sprintf(" [%s:%d]", path.Base(f.File), f.Line)
		}
	}

	if desktop && os.Getenv("PAISA_DEBUG") != "true" {
		log.SetReportCaller(true)
	}

	if os.Getenv("PAISA_DISABLE_LOG_FILE") != "true" {
		p, err := config.EnsureLogFilePath()
		if err == nil {
			rotateFileHook, err := rotatefilehook.NewRotateFileHook(rotatefilehook.RotateFileConfig{
				Filename:   p,
				MaxSize:    50,
				MaxBackups: 7,
				MaxAge:     30,
				Level:      log.InfoLevel,
				Formatter:  &log.JSONFormatter{},
			})
			if err == nil {
				log.AddHook(rotateFileHook)
			}
		}
	}

	if desktop {
		log.SetOutput(io.Discard)
	} else {
		log.SetFormatter(&formatter)
	}

	if hook != nil {
		log.AddHook(hook)
	}
}

func InitConfig() {
	lang := os.Getenv("LANG")
	if lang == "" {
		lang = "en_US.UTF-8"
		err := os.Setenv("LANG", lang)
		if err != nil {
			log.Warnf("Failed to set LANG: %s", err.Error())
		} else {
			log.Infof("Set LANG to %s", lang)
		}
	}

	xdgDocumentDir := filepath.Join(xdg.UserDirs.Documents, "paisa")
	xdgDocumentPath := filepath.Join(xdgDocumentDir, "paisa.yaml")
	if envConfigFile := os.Getenv("PAISA_CONFIG"); envConfigFile != "" {
		config.LoadConfigFile(envConfigFile)
	} else if configFile != "" {
		config.LoadConfigFile(configFile)
	} else if dataDir := os.Getenv("PAISA_DATA_DIR"); dataDir != "" {
		dataDir, err := filepath.Abs(dataDir)
		if err != nil {
			log.Fatalf("Invalid Paisa data directory %q: %s", dataDir, err)
		}
		info, err := os.Stat(dataDir)
		if err != nil {
			log.Fatalf("Paisa data directory %q is unavailable: %s", dataDir, err)
		}
		if !info.IsDir() {
			log.Fatalf("Paisa data directory %q is not a folder", dataDir)
		}
		selectedConfigPath := filepath.Join(dataDir, "paisa.yaml")
		if !utils.FileExists(selectedConfigPath) {
			log.Fatalf("Paisa data directory %q does not contain paisa.yaml", dataDir)
		}
		config.LoadConfigFile(selectedConfigPath)
	} else if utils.FileExists("paisa.yaml") {
		config.LoadConfigFile("paisa.yaml")
	} else if utils.FileExists(xdgDocumentPath) {
		config.LoadConfigFile(xdgDocumentPath)
	} else {
		err := os.MkdirAll(xdgDocumentDir, 0755)
		if err != nil {
			log.Fatal(err)
		}
		if err := generator.MinimalConfig(xdgDocumentDir); err != nil {
			log.Fatal(err)
		}
		config.LoadConfigFile(xdgDocumentPath)
	}
}
