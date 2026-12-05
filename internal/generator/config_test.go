package generator

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestMinimalConfigJournal(t *testing.T) {
	for _, tt := range []struct {
		name    string
		journal string
	}{
		{name: "fresh directory"},
		{
			name:    "existing journal without config",
			journal: "2026/01/01 Opening balance\n    Assets:Cash  100 INR\n    Equity:Opening Balances\n",
		},
	} {
		t.Run(tt.name, func(t *testing.T) {
			dir := t.TempDir()
			journalPath := filepath.Join(dir, "main.ledger")
			if tt.journal != "" {
				if err := os.WriteFile(journalPath, []byte(tt.journal), 0600); err != nil {
					t.Fatal(err)
				}
			}

			if err := MinimalConfig(dir); err != nil {
				t.Fatal(err)
			}

			journal, err := os.ReadFile(journalPath)
			if err != nil {
				t.Fatal(err)
			}
			if string(journal) != tt.journal {
				t.Fatalf("main.ledger = %q, want %q", journal, tt.journal)
			}
			config, err := os.ReadFile(filepath.Join(dir, "paisa.yaml"))
			if err != nil {
				t.Fatal(err)
			}
			if !strings.Contains(string(config), "journal_path: 'main.ledger'\n") {
				t.Fatalf("generated config does not point to main.ledger: %s", config)
			}
		})
	}
}

func TestMinimalConfigRejectsDirectoryAsJournal(t *testing.T) {
	dir := t.TempDir()
	if err := os.Mkdir(filepath.Join(dir, "main.ledger"), 0755); err != nil {
		t.Fatal(err)
	}

	if err := MinimalConfig(dir); err == nil {
		t.Fatal("expected error for directory at main.ledger")
	}
	if _, err := os.Stat(filepath.Join(dir, "paisa.yaml")); !os.IsNotExist(err) {
		t.Fatalf("paisa.yaml should not be created after journal error; stat error = %v", err)
	}
}
