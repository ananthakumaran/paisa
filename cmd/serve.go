package cmd

import (
	"os"
	"runtime"

	"github.com/ananthakumaran/paisa/internal/model"
	"github.com/ananthakumaran/paisa/internal/server"
	"github.com/ananthakumaran/paisa/internal/utils"
	log "github.com/sirupsen/logrus"
	"github.com/spf13/cobra"
)

var port int
var host string

var serveCmd = &cobra.Command{
	Use:   "serve",
	Short: "serve the WEB UI",
	Run: func(cmd *cobra.Command, args []string) {
		db, err := utils.OpenDB()
		if err != nil {
			log.Fatal(err)
		}
		model.AutoMigrate(db)
		if runtime.GOOS == "android" {
			if message, syncErr := model.SyncJournal(db); syncErr != nil {
				log.Warnf("Could not sync journal on Android startup: %s", message)
			}
		}

		if os.Getenv("PAISA_DEBUG") == "true" {
			db = db.Debug()
		}

		server.Listen(db, host, port)
	},
}

func init() {
	rootCmd.AddCommand(serveCmd)
	serveCmd.Flags().IntVarP(&port, "port", "p", 7500, "port to listen on")
	serveCmd.Flags().StringVar(&host, "host", "127.0.0.1", "host to listen on (use 0.0.0.0 for all interfaces)")
}
