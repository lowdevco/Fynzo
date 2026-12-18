# Fynzo — Android App Spec (v1)

Personal finance tracker. Kotlin + Jetpack Compose. Ported from the earlier Django version
(commit `8fd07ac`), which already defined the data model: accounts, categories,
transactions, budgets, goals, subscriptions.

## 1. Features (v1)

| Screen | What it does |
|---|---|
| **Dashboard** | Total balance, this month's income / expense, income-vs-expense chart, spending by category |
| **Accounts** | List/add/edit/delete accounts (Checking, Savings, Credit Card, Cash). Balance per account |
| **Transactions** | Add income / expense / transfer. Filter by month, account, category. Edit, delete |
| **Categories** | Income and expense categories with a colour. Default set seeded on first launch |
| **Budgets** | Monthly limit per expense category; shows spent vs limit |
| **Goals** | Savings goal with target, saved so far, optional deadline |
| **Subscriptions** | Recurring bills (weekly/monthly/yearly) with next due date and a reminder notification |
| **Settings** | Currency (default INR), theme, backup export/import |

Dropped from the web version: `NavigationItem` and `DashboardModule` (they were for a
DB-driven web sidebar; on Android the nav bar and dashboard are fixed in code).
Also dropped: login/users. v1 is a single-user, on-device app.

## 2. How data is saved

Everything is stored **on the phone**, offline, no server.

| What | Where |
|---|---|
| Accounts, categories, transactions, budgets, goals, subscriptions | **Room** (SQLite) database `fynzo.db` |
| Settings (currency, theme, first-launch flag) | **DataStore Preferences** |
| Backup | Export/import one JSON file via the system file picker; plus Android Auto Backup to Google Drive |

### Rules that keep the numbers correct
- **Money is stored as `Long` in minor units** (paise: ₹12.50 → `1250`). Never `Double`; floats cause rounding errors.
- **Account balance is calculated, not saved**: `openingBalance + income − expense ± transfers`.
  Editing or deleting a transaction can't leave a balance out of sync.
- **Dates** saved as `LocalDate` → epoch day (`Long`); timestamps as epoch millis.
- **Transfers** (e.g. paying a credit card from a savings account) are a transaction type with a
  `toAccountId`, so they don't show up as income or expense.
- **Deleting** an account deletes its transactions (asks first). Deleting a category sets its
  transactions to "Uncategorised" (`SET NULL`), same as the Django model.

## 3. Database tables

```
accounts       id, name, type(CHECKING|SAVINGS|CREDIT|CASH), openingBalance:Long, currency, createdAt
categories     id, name, type(INCOME|EXPENSE), color:Int
transactions   id, accountId→accounts, toAccountId→accounts?, categoryId→categories?,
               amount:Long, type(INCOME|EXPENSE|TRANSFER), date:epochDay, note, createdAt
budgets        id, categoryId→categories, amount:Long, month:"yyyy-MM"   UNIQUE(categoryId, month)
goals          id, name, targetAmount:Long, savedAmount:Long, deadline:epochDay?
subscriptions  id, name, amount:Long, cycle(WEEKLY|MONTHLY|YEARLY), nextDueDate:epochDay, accountId?
```
Indexes on `transactions(date)`, `transactions(accountId)`, `transactions(categoryId)`.

Every table also has `updatedAt:Long` and `deletedAt:Long?`, and `id` is a UUID `String`,
not an auto-increment number. v1 doesn't need them, but future Drive sync does (two phones
can't produce the same id, and deletes must sync). Adding them later would need a migration.

## 4. Tech stack

- Kotlin, Jetpack Compose, Material 3, Navigation Compose
- Room (+ KSP) for the database, Kotlin Flow so screens update live
- DataStore for settings
- WorkManager: one daily job for subscription reminders
- Plain ViewModels; the database lives in `FynzoApp` (no Hilt until it's needed)
- Min SDK 26 (needed for `java.time`)

## 5. Code layout (single module)

```
app/src/main/java/com/lowdevco/fynzo/
  data/        entities, DAOs, FynzoDatabase, Money helpers (ViewModels call DAOs directly)
  ui/          dashboard/, accounts/, transactions/, budgets/, goals/, subscriptions/, settings/
  work/        SubscriptionReminderWorker
  FynzoApp.kt  Application + AppContainer
  MainActivity.kt
```

## 6. Build order

1. Project skeleton, Room DB, accounts + categories
2. Transactions (add/list/filter) + calculated balances
3. Dashboard numbers and charts
4. Budgets, goals
5. Subscriptions + reminder worker
6. Settings + JSON backup/restore

## Later (not v1)

### Google sign-in + Google Drive sync
- Sign-in: Credential Manager ("Sign in with Google"), then the Google Authorization API for
  the `drive.appdata` scope.
- Storage: one JSON snapshot file in the user's Drive **appDataFolder**. It's hidden from the
  user's Drive, only Fynzo can read it, and it uses the user's own Drive storage, so there are
  no server costs. Drive is file storage, not a database: Room stays the real database and
  Drive only holds the copy.
- Sync: a WorkManager job runs when the phone is online. It downloads the file, merges row by
  row (newer `updatedAt` wins, `deletedAt` removes the row), writes Room, and uploads the
  merged file.
- Needs: a Google Cloud project, an OAuth consent screen, and Google's verification before
  public release.

Other ideas: multiple currencies with conversion, SMS/bank import, app lock with biometrics,
widgets.
