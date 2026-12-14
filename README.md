# ManageMoney

Etiqa Digital Payout via eMoney. Special Topic project by **I9 CORE**.

Spring Boot (Spring MVC) + Thymeleaf + Spring Data JPA + H2.

## Run

Requirements: JDK 17 or newer. No need to install Maven, the project includes the Maven wrapper.

```bash
./mvnw spring-boot:run        # macOS / Linux
mvnw.cmd spring-boot:run      # Windows
```

Or open the project in IntelliJ / VS Code and run `ManageMoneyApplication`.

Open http://localhost:8080. Sample data is loaded every time the app starts (H2 in-memory).

| Role | Username | Password |
|---|---|---|
| Customer | `ali` | `Customer@123` |
| Customer | `siti` | `Customer@123` |
| Customer (locked, for unlock demo) | `chong` | `Customer@123` |
| Finance / claims officer | `officer` | `Officer@123` |
| Administrator | `admin` | `Admin@123` |
| Administrator / compliance auditor (M8 audit review) | `auditor` | `Auditor@123` |
| Second finance officer (MC004 four-eyes check) | `officer2` | `Officer@123` |

Login always asks for an OTP. The OTP is shown on screen as a "simulated SMS".

H2 console: http://localhost:8080/h2-console (JDBC URL `jdbc:h2:mem:managemoney`, user `sa`, no password).

MySQL (optional): create nothing, just run with `./mvnw spring-boot:run -Dspring-boot.run.profiles=mysql` and edit `application-mysql.properties` for your username/password.

## Architecture

```
Browser
  -> AuthInterceptor (login check, MFA check, role check, logs bypass attempts)
  -> Controller (one per module)
  -> Service (business rules, fraud engine, OTP, bank gateway simulator)
  -> Repository (Spring Data JPA)
  -> H2 / MySQL
View = Thymeleaf templates in src/main/resources/templates
```

Packages: `model`, `repository`, `service`, `controller`, `config`.

Main data flow: claim submitted (M1) -> fraud check -> officer approves -> Etiqa payout record created (M6) + eMoney wallet credited (M7) -> customer sees balance (M5) -> withdraws with OTP (M3) -> officer verifies and sends to bank (M4) -> failures retried or reversed, everything notified and logged (M8).

## Modules and owners

| # | Module | Owner | Use cases | Main files |
|---|---|---|---|---|
| M1 | Claim Management | Kesava | UC001 Submit Claim, UC002 Approve/Reject Claim, MC001 Fraud Detection | `ClaimController`, `ClaimReviewController`, `ClaimService`, `FraudDetectionService`, `templates/claims/*`, `templates/officer/claim*` |
| M2 | Authentication & Security | Kesava | UC003 Authenticate User, UC004 Manage User | `AuthController` (login), `AuthService`, `UserManagementController`, `templates/auth/login.html`, `templates/admin/*` |
| M3 | Withdrawal | Raid | UC005 Manage Bank Account, UC006 Request Withdrawal, UC007 Track Withdrawal Status, MC002 Unauthorized Withdrawal | `BankAccountController`, `WithdrawalController`, `BankAccountService`, `WithdrawalService`, `templates/withdrawal/*` |
| M4 | Withdrawal Verification | Raid | UC008 Review Withdrawal, UC009 Approve/Reject Withdrawal, UC010 Process Payout to Bank | `WithdrawalVerificationController`, `WithdrawalVerificationService`, `BankGatewaySimulator`, `templates/officer/withdrawal*` |
| M5 | eMoney Wallet & Transactions | Ahmed | UC011 View Wallet Balance, UC012 View Transaction History, UC013 View Transaction Details | `WalletController`, `WalletService`, `templates/wallet/*` |
| M6 | Transaction Reconciliation | Ahmed | UC014 Review Payout Records, UC015 Match Transactions, UC016 Manage Discrepancies | `ReconciliationController`, `ReconciliationService`, `templates/reconciliation/*` |
| M7 | User Access & Authentication | Maha | Registration, UC017 Credit eMoney Wallet (customer top-up from bank), UC018 MFA Authentication, MC003 Bypass Authentication, account security, login activity | `AuthController` (register, MFA), `UserAccessService`, `OtpService`, `AuthInterceptor`, `TopUpController`, `TopUpReportController`, `TopUpService`, `BankGatewaySimulator.debitCustomer`, `AccountSecurityController`, `SecurityActivityController`, `WalletCreditController` (officer credit adjustment), `WalletCreditService`, `templates/topup/*`, `templates/monitoring/topups.html`, `templates/security/*`, `templates/auth/register.html`, `templates/auth/mfa.html`, `templates/officer/credit.html` |
| M8 | Failure Handling, Compliance & Monitoring | Maha | UC019 Handle Failure/Retry, UC020 Receive Notification, UC021 Relation & Change Logging, MC004 Duplicate Payout, compliance report, monitoring dashboard | `MonitoringController`, `MonitoringDashboardController`, `EscalationController`, `ComplianceController`, `FailureHandlingService`, `NotificationService`, `AuditService`, `DuplicatePayoutService`, `ComplianceReportService`, `MonitoringDashboardService`, `config/ChangeLogListener`, `config/MonitoringScheduler`, `config/CsvUtil`, `templates/monitoring/*`, `templates/admin/audit-review.html` |

Shared: `model/*` (entities), `repository/*`, `templates/fragments/layout.html` (sidebar, top bar), `config/DataSeeder.java` (sample data).

## Business rules (for the demo)

- **Lockout:** 3 wrong passwords locks the account. Admin unlocks it in Manage Users.
- **MFA:** every login needs a 6-digit OTP (5 minute expiry). Opening any page before OTP redirects back to `/mfa` and is logged.
- **Role access:** customers cannot open `/officer/**` or `/admin/**`. Officers cannot open customer or admin pages. Attempts are logged as `BYPASS_ATTEMPT`.
- **Fraud score:** amount above RM 50,000 (+40), same policy claimed in 30 days (+30), 3+ claims in 30 days (+30), cashback/surplus above RM 5,000 (+20), account younger than 7 days (+10). Score 50 or more = FLAGGED, officer must write remarks to approve.
- **Withdrawal:** minimum RM 10, daily limit RM 5,000, OTP required, 3 wrong OTPs cancels the request. Money is held (debited) on request, refunded if rejected or reversed. Bank account holder name must match the customer name.
- **Bank simulator:** account number ending `0` fails on first attempt (timeout) and succeeds on retry. Ending `00` always fails, so after 3 retries the payout is reversed.
- **MFA lockout (UC018):** 3 wrong OTP codes in one login locks the account. A new OTP is sent after every wrong code.
- **Bypass protection (MC003):** 3 blocked page attempts in one session (skipping MFA or opening another role's pages) signs the user out and alerts the administrators.
- **Failure handling (UC019):** a scheduler retries failed payouts every 2 minutes (max 3). After that the payout is escalated as a case. An officer takes the case and approves a manual resolution: retry once more, or reverse and refund. The "Run scheduler now" button skips the wait in the demo.
- **Notifications (UC020):** always in-app. E-mail and SMS (simulated) follow each user's preferences. SMS to numbers ending in 3 fails once and succeeds on retry (Siti has SMS on). Failed deliveries are retried up to 3 times, then logged.
- **Change logging (UC021):** every update to users, claims, withdrawals, wallets, bank accounts, payout records, discrepancies, cases and held credits is logged with old and new value, who did it and which customer it belongs to. Warnings, critical events and sensitive changes are flagged. An administrator reviews them on Audit Review (not their own actions).
- **Duplicate payout (MC004):** a credit with a payout reference that was already credited is blocked and logged as CRITICAL. A credit with the same amount for the same customer within 7 days under another reference is held as a potential duplicate until a different officer releases or blocks it.
- **Wallet top-up (UC017):** a customer tops up the eMoney wallet from one of their own registered bank accounts. Minimum RM 10, daily limit RM 3,000, OTP required (3 wrong OTPs cancel). The bank debit is simulated: account number ending `0` times out once and succeeds on retry, ending `00` has insufficient funds every time (permanently failed after 3 retries), ending `99` is closed (permanently failed at once, no retry). Failed top-ups are retried by the scheduler; the customer can also retry or cancel. The officer "Credit Adjustment" page stays for manual credits with a payout reference (MC004).
- **Account security (M7):** change password (8+ characters with upper, lower, number and symbol; the last 3 passwords cannot be reused). Changing the password or pressing "Sign out all other sessions" signs out every other browser of that user. A security alert is sent when someone signs in from a new device/browser.
- **Reports:** Audit & Change Log has date/module/severity/actor filters and CSV export. Compliance Report shows security, payout and top-up figures per day, with CSV export and print. Top-up History (customer) and Top-up Report (officer) have status/date filters, totals and CSV export. Monitoring Dashboard shows live counters and daily charts for 7/14/30 days.
- **Reconciliation:** each Etiqa payout record is matched with the wallet credit that has the same reference. Missing credit or different amount creates a discrepancy. Sample data has one of each (`PO-251201-700001`, `PO-251203-700002`).

## Suggested video flow (10-15 min)

1. **Intro + architecture (1-2 min):** System Modules page, explain MVC layers and data flow.
2. **Kesava (M1, M2):** login as `ali`, submit claim. Login as `officer`, review claims, open flagged claim (fraud score), approve one, reject one. Login as `admin`, show Manage Users, unlock `chong`, Security Events.
3. **Raid (M3, M4):** as `ali`, add bank account (show name mismatch error), withdraw with OTP, track status timeline. As `officer`, approve and send to bank, show reject + refund.
4. **Ahmed (M5, M6):** as `ali`, wallet balance, history with filters, transaction detail. As `officer`, Payout Records, Run matching, open discrepancies, resolve one, Recon Report.
5. **Maha (M7, M8):**
   - Register a new customer. Log in, enter a wrong OTP twice (new code each time, attempts left shown), then the right one. Open *My Login Activity*.
   - As `ali`: *Top Up Wallet* RM 100 from Maybank with OTP -> successful, balance updated. Add a bank account ending in `99` and top up from it -> permanently failed at once. Top up from CIMB (ends in `0`) -> failed, then *Retry now* succeeds. *Top-up History*: filter and export CSV.
   - As `officer`: *Failed Payouts* -> "Run scheduler now": Siti's failed top-up and the failed payout are retried. *Top-up Report*: filters, success rate, CSV.
   - Log in as `ali`, open `/admin/users` three times: signed out automatically (MC003). Log in as `siti` and enter three wrong OTPs: the account locks (unlock it as `admin`).
   - *Account Security* as `ali`: try to reuse `Customer@123` (blocked), change the password, and show that a second browser signed in as `ali` is signed out. Sign in from another browser: "new device" alert in Notifications.
   - As `ali`: *Notification Settings*, turn SMS on, save. Notifications show IN-APP / EMAIL / SMS delivery status. Delete a notification.
   - As `officer`: *Credit Adjustment* with an existing payout reference (blocked). Credit Siti RM 1050 under a new reference (held as potential duplicate). Log in as `officer2` and release or block it.
   - *Failed Payouts*: watch retries, then the escalated case. Open *Escalations*, take the case, add a note, reverse and refund.
   - *Monitoring Dashboard*: tiles, daily charts, delivery rates, 7/14/30 days.
   - As `admin`: change a user's role in Manage Users. As `auditor`: *Audit & Change Log* shows the old and new value; *Audit Review* marks it reviewed. *Compliance Report*: export CSV and print.
6. **Integration (1 min):** show one claim going all the way to bank credit and the audit log entries it created.
