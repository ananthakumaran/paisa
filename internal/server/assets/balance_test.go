package assets

import (
	"testing"
	"time"

	"github.com/ananthakumaran/paisa/internal/cache"
	"github.com/ananthakumaran/paisa/internal/config"
	"github.com/ananthakumaran/paisa/internal/model"
	"github.com/ananthakumaran/paisa/internal/model/posting"
	"github.com/shopspring/decimal"
	"github.com/stretchr/testify/require"
	"gorm.io/driver/sqlite"
	"gorm.io/gorm"
	"gorm.io/gorm/logger"
)

// A sale with realized capital gains adds an Income:CapitalGains posting
// to the breakdown's postings. That posting must not affect the units
// accumulated from earlier purchases, whether the gain is denominated in
// the default currency or another one: buy 10, sell 5 (with capital
// gains), buy 2 leaves 7 units.
func TestComputeBreakdownBalanceUnitsWithCapitalGains(t *testing.T) {
	require.NoError(t, config.LoadConfig([]byte(
		`{"journal_path":"main.ledger","db_path":"paisa.db","default_currency":"EUR","time_zone":"UTC"}`), ""))

	db, err := gorm.Open(sqlite.Open(":memory:"), &gorm.Config{Logger: logger.Default.LogMode(logger.Silent)})
	require.NoError(t, err)
	sqlDB, err := db.DB()
	require.NoError(t, err)
	sqlDB.SetMaxOpenConns(1)
	t.Cleanup(func() { require.NoError(t, sqlDB.Close()) })
	model.AutoMigrate(db)
	cache.Clear()
	t.Cleanup(cache.Clear)

	account := "Assets:Equity:Stock:TestStock"
	date := time.Date(2022, 1, 2, 0, 0, 0, 0, time.UTC)
	for _, gainCommodity := range []string{"EUR", "USD"} {
		postings := []posting.Posting{
			{Date: date, Account: account, Commodity: "TEST_STOCK",
				Quantity: decimal.NewFromInt(10), Amount: decimal.NewFromInt(100)},
			{Date: date.AddDate(0, 1, 0), Account: account, Commodity: "TEST_STOCK",
				Quantity: decimal.NewFromInt(-5), Amount: decimal.NewFromInt(-60)},
			{Date: date.AddDate(0, 1, 0), Account: "Income:CapitalGains:Equity:Stock:TestStock", Commodity: gainCommodity,
				Quantity: decimal.NewFromInt(-10), Amount: decimal.NewFromInt(-10)},
			{Date: date.AddDate(0, 2, 0), Account: account, Commodity: "TEST_STOCK",
				Quantity: decimal.NewFromInt(2), Amount: decimal.NewFromInt(26)},
		}

		breakdown := ComputeBreakdown(db, postings, true, account)
		require.True(t, breakdown.BalanceUnits.Equal(decimal.NewFromInt(7)),
			"gain in %s: expected 7 balance units, got %s", gainCommodity, breakdown.BalanceUnits)
	}
}
