package server

import (
	"testing"
	"time"

	"github.com/ananthakumaran/paisa/internal/config"
	"github.com/ananthakumaran/paisa/internal/model/posting"
	"github.com/shopspring/decimal"
	"github.com/stretchr/testify/assert"
)

func TestComputeBillsStatementDates(t *testing.T) {
	tests := []struct {
		name            string
		statementEndDay int
		dueDay          int
		purchase        string
		start           string
		end             string
		due             string
	}{
		{"31st in a 31-day month", 31, 20, "2026-03-10", "2026-03-01", "2026-03-31", "2026-04-20"},
		{"31st in a 30-day month", 31, 20, "2026-04-10", "2026-04-01", "2026-04-30", "2026-05-20"},
		{"31st in February", 31, 20, "2026-02-10", "2026-02-01", "2026-02-28", "2026-03-20"},
		{"31st in a leap February", 31, 20, "2028-02-10", "2028-02-01", "2028-02-29", "2028-03-20"},
		{"30th in a 31-day month", 30, 15, "2026-05-10", "2026-05-01", "2026-05-30", "2026-06-15"},
		{"30th in February", 30, 15, "2026-02-10", "2026-01-31", "2026-02-28", "2026-03-15"},
		{"30th in a leap February", 30, 15, "2028-02-10", "2028-01-31", "2028-02-29", "2028-03-15"},
		{"30th in March", 30, 15, "2026-03-10", "2026-03-01", "2026-03-30", "2026-04-15"},
		{"29th in February", 29, 15, "2026-02-10", "2026-01-30", "2026-02-28", "2026-03-15"},
		{"29th in a leap February", 29, 15, "2028-02-10", "2028-01-30", "2028-02-29", "2028-03-15"},
		{"28th in February", 28, 15, "2026-02-10", "2026-01-29", "2026-02-28", "2026-03-15"},
		{"31st in December", 31, 20, "2026-12-10", "2026-12-01", "2026-12-31", "2027-01-20"},
		{"31st in January", 31, 20, "2027-01-10", "2027-01-01", "2027-01-31", "2027-02-20"},
		{"30th over the turn of the year", 30, 15, "2026-12-31", "2026-12-31", "2027-01-30", "2027-02-15"},
		{"due on the 31st of a 30-day month", 8, 31, "2026-04-05", "2026-03-09", "2026-04-08", "2026-04-30"},
		{"due on the 30th of February", 30, 30, "2027-01-10", "2026-12-31", "2027-01-30", "2027-02-28"},
	}

	for _, test := range tests {
		t.Run(test.name, func(t *testing.T) {
			purchase, err := time.ParseInLocation(time.DateOnly, test.purchase, config.TimeZone())
			assert.NoError(t, err)
			card := config.CreditCard{StatementEndDay: test.statementEndDay, DueDay: test.dueDay}
			postings := []posting.Posting{{Date: purchase, Amount: decimal.NewFromInt(-100)}}

			bills := computeBills(nil, card, postings, false)

			if assert.Len(t, bills, 1) {
				assert.Equal(t, test.start, bills[0].StatementStartDate.Format(time.DateOnly), "statement start")
				assert.Equal(t, test.end, bills[0].StatementEndDate.Format(time.DateOnly), "statement end")
				assert.Equal(t, test.due, bills[0].DueDate.Format(time.DateOnly), "due date")
			}
		})
	}
}
