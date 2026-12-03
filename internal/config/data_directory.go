package config

import (
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"
)

func dataDirectoryPreferencePath() (string, error) {
	configDir, err := os.UserConfigDir()
	if err != nil {
		return "", fmt.Errorf("find the user config directory: %w", err)
	}
	return filepath.Join(configDir, "paisa", "data-directory"), nil
}

// LoadDataDirectoryPreference returns the desktop app's selected data directory.
// An empty value means that the default Documents/paisa directory should be used.
func LoadDataDirectoryPreference() (string, error) {
	path, err := dataDirectoryPreferencePath()
	if err != nil {
		return "", err
	}

	content, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		return "", nil
	}
	if err != nil {
		return "", fmt.Errorf("read data directory setting %q: %w", path, err)
	}

	directory := strings.TrimSpace(string(content))
	if directory == "" {
		return "", nil
	}

	directory, err = filepath.Abs(directory)
	if err != nil {
		return "", fmt.Errorf("resolve data directory %q: %w", directory, err)
	}
	return directory, nil
}

// SaveDataDirectoryPreference stores the desktop app's selected data directory.
func SaveDataDirectoryPreference(directory string) error {
	directory, err := filepath.Abs(directory)
	if err != nil {
		return fmt.Errorf("resolve data directory %q: %w", directory, err)
	}

	path, err := dataDirectoryPreferencePath()
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0750); err != nil {
		return fmt.Errorf("create data directory settings folder: %w", err)
	}

	temporary, err := os.CreateTemp(filepath.Dir(path), ".data-directory-*")
	if err != nil {
		return fmt.Errorf("create data directory setting: %w", err)
	}
	temporaryPath := temporary.Name()
	defer os.Remove(temporaryPath)

	if err := temporary.Chmod(0600); err != nil {
		_ = temporary.Close()
		return fmt.Errorf("set data directory setting permissions: %w", err)
	}
	if _, err := temporary.WriteString(directory + "\n"); err != nil {
		_ = temporary.Close()
		return fmt.Errorf("write data directory setting: %w", err)
	}
	if err := temporary.Sync(); err != nil {
		_ = temporary.Close()
		return fmt.Errorf("sync data directory setting: %w", err)
	}
	if err := temporary.Close(); err != nil {
		return fmt.Errorf("close data directory setting: %w", err)
	}
	if err := os.Rename(temporaryPath, path); err != nil {
		return fmt.Errorf("save data directory setting: %w", err)
	}
	return nil
}
