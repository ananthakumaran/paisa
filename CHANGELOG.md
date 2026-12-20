# CHANGELOG

### Unreleased

### 0.8.2 (2026-12-20)

* Fix first-run setup emptying an existing `main.ledger` when `paisa.yaml` is missing.
* Let users create the configured journal from the editor when no journal files exist. ([#372](https://github.com/ananthakumaran/paisa/issues/372))
* Show amounts on both sides of the monthly and yearly expense timelines.
* Fix JavaScript dialogs in the macOS desktop app. ([#376](https://github.com/ananthakumaran/paisa/issues/376))
* Add a [Docker Compose example](https://paisa.fyi/getting-started/installation/#docker) to the installation guide.

#### Breaking Changes :rotating_light:

**Docker images now run as UID/GID `10001:10001` and store data in `/data/paisa`.** ([#124](https://github.com/ananthakumaran/paisa/issues/124))

To upgrade an existing Docker installation:

1. Stop Paisa and back up its data.
2. Keep the same host directory or named volume, but change the container mount destination from `/root/Documents/paisa` to `/data/paisa`.
3. Update any absolute paths that use the old location, including `PAISA_CONFIG` if set. Paths relative to `paisa.yaml` do not need to change.
4. Make sure UID/GID `10001:10001` can write to the mounted directory and files. On Linux, if the bind mount is already owned by your user, you can instead pass `--user "$(id -u):$(id -g)" -e PAISA_DISABLE_LOG_FILE=true`.
5. Restart Paisa and check that it loaded your existing config and data.

To run as root with the **new layout**, add `--user 0:0` (Compose: `user: "0:0"`). To temporarily keep the **old layout** too, use the old mount destination and restore the working directory and environment:

```sh
docker run --user 0:0 --workdir /root \
  -e HOME=/root -e XDG_DOCUMENTS_DIR=/root/Documents \
  --mount type=bind,source=/path/to/existing/paisa,target=/root/Documents/paisa \
  -p 127.0.0.1:7500:7500 ananthakumaran/paisa:latest
```

In Compose, use the equivalent `user`, `working_dir`, `environment`, and `volumes` settings.

### 0.8.1 (2026-10-05)

* Add System theme mode to the app and documentation, following your device's light/dark preference by default.
* `paisa serve` now listens only on `127.0.0.1` by default. For network access, pass `--host 0.0.0.0` or an explicit interface address. Docker images still listen on all interfaces inside the container. ([#333](https://github.com/ananthakumaran/paisa/issues/333))
* Support Beancount 3 with standalone `beanquery`, while retaining Beancount 2 support. ([#331](https://github.com/ananthakumaran/paisa/issues/331))
* Fix price sync for quoted commodity names and handle unexpected Yahoo Finance responses without panicking.
* Embed timezone data for reliable timezone handling.
* Fix Indian capital gains calculations and add listed-debt support.
* Allow newlines and additional escaped characters in import data.

### 0.8.0 (2026-11-15)

* Choose the currency of downloaded investment prices for every price provider.
* Add a `currency` commodity type for exchange rates.
* Add FinBodhi providers for stocks, mutual funds, and SIFs.
* Rename Purified Bytes price providers to FinBodhi and migrate existing configuration codes.
* Report incomplete exchange-rate settings and missing historical rates.
* Fix silver prices being 100 times too high ([#353](https://github.com/ananthakumaran/paisa/issues/353)). Select **Update Prices** to refresh existing prices.
* Skip investment-return calculations for checking accounts.
* Fix payment statuses for rounded credit-card bills and double-counted budget rollovers in projected balances.
* Fix expense chart label overlaps and budget amount styling.
* Fix Beancount commodities containing digits and hledger forecast detection with automatic postings.
* Fix validation of nested journal includes, reject journal filenames with mismatched extensions, and support import columns beyond Z and locale-aware number formats.

#### Breaking Changes :rotating_light:

**Yahoo and Alpha Vantage users need to check their price settings.**
You now choose the currency in which prices are supplied, and add an
exchange rate when it differs from the currency used in your reports.

For example, suppose your reports use INR and you own Apple shares.
Yahoo supplies Apple's price in USD. Set it up as follows:

1. Under **Configuration → Commodities**, open Apple's price settings.
   Set **Quote commodity** to **USD**. This field means “the currency of
   the price supplied by the provider.”
2. Add another entry named **USD**, with **Type: currency**. Choose
   **Yahoo Finance** as its price provider and **USDINR=X** as its code.
   This supplies the number of rupees worth one dollar.
3. Save the configuration.
4. Select **Update Prices** from the top-right menu.

If an investment's price is already in the currency used in your reports,
leave **Quote commodity** empty.

MFAPI and FinBodhi's Indian mutual funds, NPS, SIFs, and metals supply
prices in INR. If your reports use another currency, choose **INR** in
their price settings and add the corresponding exchange rate. See the
[example for USD reports](https://paisa.fyi/reference/commodities/#reporting-in-another-currency).

FinBodhi's US stocks and GIFT City funds are quoted in USD. Use **USD**
as their quote commodity and add an exchange rate if needed.

Your existing transactions, including purchases written as `@ 100 USD`,
can stay unchanged. Keep any exchange rates already written in your journal.

### 0.7.8 (2026-10-21)

* Fix path traversal allowing file reads and backup deletion outside the ledger and sheet directories ([#420](https://github.com/ananthakumaran/paisa/issues/420)).
* Treat filenames literally when finding and deleting backups.

### 0.7.7 (2026-10-18)

* Allow configuring the server bind host.
* Ignore null Yahoo prices instead of treating them as zero.
* Show relative file paths and line ranges in Ledger sync errors.
* Add separate Intel and Apple Silicon macOS builds.

### 0.7.6 (2026-09-06)

* Include transaction id in the export
* Update Node.js and Go versions and remove Bun.
* Fix the ledger formula and update fonts.

### 0.7.5 (2025-12-02)

* Build fixes

### 0.7.4 (2025-02-23)
* Update price data domain
* Fix NixOS build

### 0.7.3 (2025-02-23)

* Fix yahoo price fetcher
* Build fixes

### 0.7.1 (2024-10-20)

* Fix remote code execution [vulnerability](https://github.com/ananthakumaran/paisa/issues/294)

### 0.7.0 (2024-08-26)

* Add [docker image variant](https://github.com/ananthakumaran/paisa/pull/274) for hledger and beancount
* Bug fixes

### 0.6.6 (2024-02-10)

* Improve tables (make it sortable)
* Show tabulated value on allocation page
* Show invested value on goals page
* Bug fixes

### 0.6.5 (2024-02-02)

* Add Liabilities > [Credit Card](https://paisa.fyi/reference/credit-cards) page
* Support password protected XLSX file
* Allow user to configure timezone
* Bug fixes

### 0.6.4 (2024-01-22)

* Add checking accounts balance to dashboard
* Improve template management UI
* Improve spinner and page transition
* Bug fixes

### 0.6.3 (2024-01-13)

* Introduce [Sheets](https://paisa.fyi/reference/sheets/): A notepad calculator with access to your ledger
* Remove flat option from cashflow > yearly page
* Dockerimage now installs paisa to /usr/bin
* Improve legends rendering on all pages
* Allow user to cancel pdf password prompt
* Add new warning for missing assets accounts from allocation target
* Support hledger's balance assertion
* Bug fixes

### 0.6.2 (2023-12-23)

* New logo
* Allow goals to be reordered
* Show goals on the dashboard page
* Bug fixes

### 0.6.1 (2023-12-16)

* Add new price provider: [Alpha Vantage](https://paisa.fyi/reference/commodities/#alpha-vantage)
* Make first day of the week configurable
* Support ledger strict mode
* Add user login support, go to `User Accounts` section in configuration page to enable it
* Show notes associated with a transaction/posting
* Bug fixes

### 0.6.0 (2023-12-09)

* Add individual account balance on goals page
* Add [keyboard shortcuts](https://paisa.fyi/reference/editor/) to format/save file on editor page
* Add ability to search posting/transaction by note
* Add option to reverse the order of generated transactions on import page
* Add option to clear price cache
* Bug fixes

### 0.5.9 (2023-11-26)

* Improve postings page
* Add income statement page (Cash Flow > Income Statement)
* Bug fixes

### 0.5.8 (2023-11-18)

* Add ability to specify rate, target date or monthly contribution to
  [savings goal](https://paisa.fyi/reference/goals/savings/)
* Improve price page
* Bug fixes

### 0.5.7 (2023-11-11)

* Add [goals](https://paisa.fyi/reference/goals)
* Remove retirement page (available under goals)
* Bug fixes

#### Breaking Changes :rotating_light:

Retirement page has been moved under goals. If you have used
retirement, you need to setup a new [retirement goal](https://paisa.fyi/reference/goals)

### 0.5.6 (2023-11-04)

* Add support for Income:CapitalGains
* Add option to control display precision
* Add new price provider for gold and silver (IBJA India)
* Add option to disable budget rollover
* Bug fixes

### 0.5.5 (2023-10-07)

* Support account icon customization
* Add beancount ledger client support

### 0.5.4 (2023-10-07)

* Add calendar view to recurring page
* Support [recurring period](https://paisa.fyi/reference/recurring/#period) configuration
* Support European number format
* Bug fixes

### 0.5.3 (2023-09-30)

* Add Docker Image
* Add Linux Application (deb package)
* Move import templates to configuration file
* Bug fixes

#### Breaking Changes :rotating_light:

User's custom import templates used to be stored in Database, which is
a bad idea in hindsight. It's being moved to the configuration
file. With this change, all the data in paisa.db would be transient
and can be deleted and re created from the journal and configuration
files without any data loss.

If you have custom template, take a backup before you upgrade and add
it again via new version. If you have already upgraded, you can still
get the data directly from the db file using the following query
`sqlite3 paisa.db "select * from templates";`

### 0.5.2 (2023-09-22)

* Add Desktop app
* Support password protected PDF on import page
* Bug fixes

#### Breaking Changes :rotating_light:

* The structure of price code configuration has been updated to make
  it easier to add more price provider in the future. In addition to
  the code, the provider name also has to be added. Refer the
  [config](https://paisa.fyi/reference/config/) documentation for more details

```diff
     type: mutualfund
-    code: 122639
+    price:
+      provider: in-mfapi
+      code: 122639
     harvest: 365
```


### 0.5.0 (2023-09-16)

* Add config page
* Embed ledger binary inside paisa
* Bug fixes

### 0.4.9 (2023-09-09)

* Add [search query](https://paisa.fyi/reference/bulk-edit/#search) support in transaction page
* Spends at child accounts level would be included in the budget of
  parent account.
* Fix the windows build, which was broken by the recent changes to
  ledger import
* Bug fixes

### 0.4.8 (2023-09-01)

* Add budget
* Add hierarchial cash flow
* Switch from float64 to decimal
* Bug fixes


### 0.4.7 (2023-08-19)

* Add dark mode
* Add bulk transaction editor
