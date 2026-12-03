package config

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"strings"
	"time"

	_ "embed"
	_ "time/tzdata"

	log "github.com/sirupsen/logrus"

	"dario.cat/mergo"
	"github.com/santhosh-tekuri/jsonschema/v5"

	"gopkg.in/yaml.v3"
)

type TaxCategoryType string

const (
	Debt           TaxCategoryType = "debt"
	ListedDebt     TaxCategoryType = "listed_debt"
	Equity         TaxCategoryType = "equity"
	Equity65       TaxCategoryType = "equity65"
	Equity35       TaxCategoryType = "equity35"
	UnlistedEquity TaxCategoryType = "unlisted_equity"
)

type CommodityType string

const (
	MutualFund CommodityType = "mutualfund"
	SIF        CommodityType = "sif"
	NPS        CommodityType = "nps"
	Stock      CommodityType = "stock"
	Metal      CommodityType = "metal"
	Currency   CommodityType = "currency"
	Unknown    CommodityType = "unknown"
)

type BoolType string

const (
	Yes BoolType = "yes"
	No  BoolType = "no"
)

type ImportTemplate struct {
	Name    string `json:"name" yaml:"name"`
	Content string `json:"content" yaml:"content"`
}

type Price struct {
	Provider  string `json:"provider" yaml:"provider"`
	Code      string `json:"code" yaml:"code"`
	Commodity string `json:"commodity,omitempty" yaml:"commodity,omitempty"`
}

// QuoteCommodity returns the fetched price's unit, defaulting to the reporting currency.
func (p Price) QuoteCommodity(defaultCurrency string) string {
	if p.Commodity == "" {
		return defaultCurrency
	}
	return p.Commodity
}

type Commodity struct {
	Name        string          `json:"name" yaml:"name"`
	Type        CommodityType   `json:"type" yaml:"type"`
	Price       Price           `json:"price" yaml:"price"`
	Harvest     int             `json:"harvest" yaml:"harvest"`
	TaxCategory TaxCategoryType `json:"tax_category" yaml:"tax_category"`
}

type Account struct {
	Name string `json:"name" yaml:"name"`
	Icon string `json:"icon" yaml:"icon"`
}

type UserAccount struct {
	Username string `json:"username" yaml:"username"`
	Password string `json:"password" yaml:"password"`
}

type Goals struct {
	Retirement []RetirementGoal `json:"retirement" yaml:"retirement"`
	Savings    []SavingsGoal    `json:"savings" yaml:"savings"`
}

type RetirementGoal struct {
	Name           string   `json:"name" yaml:"name"`
	Icon           string   `json:"icon" yaml:"icon"`
	SWR            float64  `json:"swr" yaml:"swr"`
	Expenses       []string `json:"expenses" yaml:"expenses"`
	Savings        []string `json:"savings" yaml:"savings"`
	YearlyExpenses float64  `json:"yearly_expenses" yaml:"yearly_expenses"`
	Priority       int      `json:"priority" yaml:"priority"`
}

type SavingsGoal struct {
	Name             string   `json:"name" yaml:"name"`
	Icon             string   `json:"icon" yaml:"icon"`
	Target           float64  `json:"target" yaml:"target"`
	TargetDate       string   `json:"target_date" yaml:"target_date"`
	Rate             float64  `json:"rate" yaml:"rate"`
	PaymentPerPeriod float64  `json:"payment_per_period" yaml:"payment_per_period"`
	Accounts         []string `json:"accounts" yaml:"accounts"`
	Priority         int      `json:"priority" yaml:"priority"`
}

type ScheduleAL struct {
	Code     string   `json:"code" yaml:"code"`
	Accounts []string `json:"accounts" yaml:"accounts"`
}

type Budget struct {
	Rollover BoolType `json:"rollover" yaml:"rollover"`
}

type AllocationTarget struct {
	Name     string   `json:"name" yaml:"name"`
	Target   float64  `json:"target" yaml:"target"`
	Accounts []string `json:"accounts" yaml:"accounts"`
}

type CreditCard struct {
	Account         string `json:"account" yaml:"account"`
	CreditLimit     int    `json:"credit_limit" yaml:"credit_limit"`
	StatementEndDay int    `json:"statement_end_day" yaml:"statement_end_day"`
	DueDay          int    `json:"due_day" yaml:"due_day"`
	Network         string `json:"network" yaml:"network"`
	Number          string `json:"number" yaml:"number"`
	ExpirationDate  string `json:"expiration_date" yaml:"expiration_date"`
}

type Config struct {
	JournalPath                string       `json:"journal_path" yaml:"journal_path"`
	DBPath                     string       `json:"db_path" yaml:"db_path"`
	SheetsDirectory            string       `json:"sheets_directory" yaml:"sheets_directory"`
	Readonly                   bool         `json:"readonly" yaml:"readonly"`
	LedgerCli                  string       `json:"ledger_cli" yaml:"ledger_cli"`
	DefaultCurrency            string       `json:"default_currency" yaml:"default_currency"`
	DisplayPrecision           int          `json:"display_precision" yaml:"display_precision"`
	AmountAlignmentColumn      int          `json:"amount_alignment_column" yaml:"amount_alignment_column"`
	Locale                     string       `json:"locale" yaml:"locale"`
	TimeZone                   string       `json:"time_zone" yaml:"time_zone"`
	FinancialYearStartingMonth time.Month   `json:"financial_year_starting_month" yaml:"financial_year_starting_month"`
	WeekStartingDay            time.Weekday `json:"week_starting_day" yaml:"week_starting_day"`
	Strict                     BoolType     `json:"strict" yaml:"strict"`

	Budget Budget `json:"budget" yaml:"budget"`

	ScheduleALs []ScheduleAL `json:"schedule_al" yaml:"schedule_al"`

	AllocationTargets []AllocationTarget `json:"allocation_targets" yaml:"allocation_targets"`

	Commodities []Commodity `json:"commodities" yaml:"commodities"`

	ImportTemplates []ImportTemplate `json:"import_templates" yaml:"import_templates"`

	Accounts []Account `json:"accounts" yaml:"accounts"`

	Goals Goals `json:"goals" yaml:"goals"`

	UserAccounts []UserAccount `json:"user_accounts" yaml:"user_accounts"`

	CreditCards []CreditCard `json:"credit_cards" yaml:"credit_cards"`
}

var config Config
var configPath string
var location *time.Location

var defaultConfig = Config{
	Readonly:                   false,
	LedgerCli:                  "ledger",
	DefaultCurrency:            "INR",
	DisplayPrecision:           0,
	AmountAlignmentColumn:      52,
	Locale:                     "en-IN",
	TimeZone:                   "",
	Budget:                     Budget{Rollover: Yes},
	FinancialYearStartingMonth: 4,
	Strict:                     No,
	WeekStartingDay:            0,
	ScheduleALs:                []ScheduleAL{},
	AllocationTargets:          []AllocationTarget{},
	Commodities:                []Commodity{},
	ImportTemplates:            []ImportTemplate{},
	Accounts:                   []Account{},
	Goals:                      Goals{Retirement: []RetirementGoal{}, Savings: []SavingsGoal{}},
	UserAccounts:               []UserAccount{},
	CreditCards:                []CreditCard{},
}

var itemsUniquePropertiesMeta = jsonschema.MustCompileString("itemsUniqueProperties.json", `{
  "properties": {
    "itemsUniqueProperties": {
      "type": "array",
      "items": {
        "type": "string"
      },
      "minItems": 1
    }
  }
}`)

type itemsUniquePropertiesSchema []string
type itemsUniquePropertiessCompiler struct{}

func (itemsUniquePropertiessCompiler) Compile(ctx jsonschema.CompilerContext, m map[string]interface{}) (jsonschema.ExtSchema, error) {

	if items, ok := m["itemsUniqueProperties"]; ok {
		itemsInterface := items.([]interface{})
		itemsString := make([]string, len(itemsInterface))
		for i, v := range itemsInterface {
			itemsString[i] = v.(string)
		}
		return itemsUniquePropertiesSchema(itemsString), nil
	}

	return nil, nil
}

func (s itemsUniquePropertiesSchema) Validate(ctx jsonschema.ValidationContext, v interface{}) error {
	for _, uniqueProperty := range s {
		items := v.([]interface{})
		seen := make(map[string]bool)
		for _, item := range items {
			itemMap := item.(map[string]interface{})
			if _, ok := itemMap[uniqueProperty]; ok {
				value := itemMap[uniqueProperty].(string)
				if seen[value] {
					return ctx.Error("itemsUniqueProperty", "duplicate %s %s", uniqueProperty, value)
				}
				seen[value] = true
			}
		}
	}
	return nil
}

//go:embed schema.json
var SchemaJson string
var schema *jsonschema.Schema

func init() {
	c := jsonschema.NewCompiler()
	c.AssertFormat = true
	c.Draft = jsonschema.Draft2020
	c.RegisterExtension("itemsUniqueProperties", itemsUniquePropertiesMeta, itemsUniquePropertiessCompiler{})
	err := c.AddResource("schema.json", strings.NewReader(SchemaJson))
	if err != nil {
		log.Fatal(err)
	}

	schema = c.MustCompile("schema.json")
}

func SaveConfigObject(config Config) error {
	content, err := yaml.Marshal(config)
	if err != nil {
		return err
	}
	return SaveConfig(content)
}

func SaveConfig(content []byte) error {
	next, nextLocation, err := parseConfig(content)
	if err != nil {
		return err
	}

	yamlContent, err := yaml.Marshal(next)
	if err != nil {
		return err
	}

	err = os.WriteFile(configPath, yamlContent, 0644)
	if err != nil {
		return err
	}

	config, location = next, nextLocation
	return nil
}

func LoadConfigFile(path string) {
	err := LoadConfigAt(path)
	if err != nil {
		log.Fatal(err)
	}
	log.Info("Using config file: ", configPath)
}

// LoadConfigAt loads a config file and makes its path the active config path.
func LoadConfigAt(path string) error {
	path, err := filepath.Abs(path)
	if err != nil {
		return err
	}

	content, err := os.ReadFile(path)
	if err != nil {
		return fmt.Errorf("failed to read config file %q: %w", path, err)
	}

	next, nextLocation, err := parseConfig(content)
	if err != nil {
		return err
	}

	config, location, configPath = next, nextLocation, path
	return nil
}

func normalizePriceProvider(provider string) string {
	switch provider {
	case "com-purifiedbytes-nps":
		return "com-finbodhi-nps"
	case "com-purifiedbytes-metal":
		return "com-finbodhi-metal"
	}
	return provider
}

func normalizeConfig(value interface{}) {
	root, _ := value.(map[string]interface{})
	commodities, _ := root["commodities"].([]interface{})
	for _, value := range commodities {
		commodity, _ := value.(map[string]interface{})
		price, _ := commodity["price"].(map[string]interface{})
		if provider, ok := price["provider"].(string); ok {
			price["provider"] = normalizePriceProvider(provider)
		}
	}
}

func LoadConfig(content []byte, cp string) error {
	next, nextLocation, err := parseConfig(content)
	if err != nil {
		return err
	}

	config, location = next, nextLocation
	if cp != "" && configPath == "" {
		configPath = cp
	}
	return nil
}

func parseConfig(content []byte) (Config, *time.Location, error) {
	var configJson interface{}
	err := yaml.Unmarshal(content, &configJson)
	if err != nil {
		return Config{}, nil, err
	}

	normalizeConfig(configJson)

	err = schema.Validate(configJson)
	if err != nil {
		return Config{}, nil, errors.New(fmt.Sprintf("Invalid configuration\n%#v", err))
	}

	// Decode the original YAML to preserve formatting of numeric commodity codes.
	var next Config
	err = yaml.Unmarshal(content, &next)
	if err != nil {
		return Config{}, nil, err
	}

	for i := range next.Commodities {
		next.Commodities[i].Price.Provider = normalizePriceProvider(next.Commodities[i].Price.Provider)
	}

	err = mergo.Merge(&next, defaultConfig, mergo.WithOverrideEmptySlice)
	if err != nil {
		return Config{}, nil, err
	}

	if _, err := next.OrderedPriceCommodities(); err != nil {
		return Config{}, nil, err
	}

	nextLocation := time.Local
	if next.TimeZone != "" {
		nextLocation, err = time.LoadLocation(next.TimeZone)
		if err != nil {
			return Config{}, nil, errors.New(fmt.Sprintf("Invalid time zone: %s\n%#v", next.TimeZone, err))
		}
	}

	return next, nextLocation, nil
}

func GetConfig() Config {
	return config
}

// ParseConfig validates and returns config content without changing active config state.
func ParseConfig(content []byte) (Config, error) {
	next, _, err := parseConfig(content)
	return next, err
}

func GetJournalPath() string {
	if !filepath.IsAbs(config.JournalPath) {
		return filepath.Join(GetConfigDir(), config.JournalPath)
	}

	return config.JournalPath
}

func GetSheetDir() string {
	if config.SheetsDirectory == "" {
		return filepath.Dir(GetJournalPath())
	}

	dir := config.SheetsDirectory
	if !filepath.IsAbs(config.SheetsDirectory) {
		dir = filepath.Join(GetConfigDir(), config.SheetsDirectory)
	}

	err := os.MkdirAll(dir, 0750)
	if err != nil {
		log.Fatal("Failed to create sheets directory", err)
	}

	return dir
}

func GetDBPath() string {
	if runtime.GOOS == "android" {
		if dbPath := os.Getenv("PAISA_DB_PATH"); dbPath != "" {
			return dbPath
		}
	}

	if !filepath.IsAbs(config.DBPath) {
		return filepath.Join(GetConfigDir(), config.DBPath)
	}

	return config.DBPath
}

func GetConfigDir() string {
	return filepath.Dir(configPath)
}

func GetConfigPath() string {
	return configPath
}

func GetSchema() any {
	var schemaObject any
	err := json.Unmarshal([]byte(SchemaJson), &schemaObject)
	if err != nil {
		log.Fatal(err)
	}
	return schemaObject
}

func EnsureLogFilePath() (string, error) {
	cacheDir, err := os.UserCacheDir()
	if err != nil {
		return "", err
	}

	path := filepath.Join(cacheDir, "paisa", "paisa.log")

	err = os.MkdirAll(filepath.Dir(path), 0750)
	if err != nil {
		return "", err
	}

	file, err := os.OpenFile(path, os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0640)
	if err != nil {
		return "", err
	}

	err = file.Close()
	if err != nil {
		return "", err
	}

	return path, err
}

func DefaultCurrency() string {
	return config.DefaultCurrency
}

func TimeZone() *time.Location {
	if location != nil {
		return location
	}

	return time.Local
}
