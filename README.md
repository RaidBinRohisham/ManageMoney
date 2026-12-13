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
| M7 | User Access & Authentication | Maha | Registration, UC017 Credit eMoney Wallet, UC018 MFA Authentication, MC003 Bypass Authentication | `AuthController` (register, MFA), `UserAccessService`, `OtpService`, `AuthInterceptor`, `WalletCreditController`, `WalletCreditService`, `templates/auth/register.html`, `templates/auth/mfa.html`, `templates/officer/credit.html` |
| M8 | Failure Handling, Compliance & Monitoring | Maha | UC019 Handle Failure/Retry, UC020 Receive Notification, UC021 Audit & Change Logging, MC004 Duplicate Payout | `MonitoringController`, `FailureHandlingService`, `NotificationService`, `AuditService`, `templates/monitoring/*` |

Shared: `model/*` (entities), `repository/*`, `templates/fragments/layout.html` (sidebar, top bar), `config/DataSeeder.java` (sample data).

## Business rules (for the demo)

- **Lockout:** 3 wrong passwords locks the account. Admin unlocks it in Manage Users.
- **MFA:** every login needs a 6-digit OTP (5 minute expiry). Opening any page before OTP redirects back to `/mfa` and is logged.
- **Role access:** customers cannot open `/officer/**` or `/admin/**`. Officers cannot open customer or admin pages. Attempts are logged as `BYPASS_ATTEMPT`.
- **Fraud score:** amount above RM 50,000 (+40), same policy claimed in 30 days (+30), 3+ claims in 30 days (+30), cashback/surplus above RM 5,000 (+20), account younger than 7 days (+10). Score 50 or more = FLAGGED, officer must write remarks to approve.
- **Withdrawal:** minimum RM 10, daily limit RM 5,000, OTP required, 3 wrong OTPs cancels the request. Money is held (debited) on request, refunded if rejected or reversed. Bank account holder name must match the customer name.
- **Bank simulator:** account number ending `0` fails on first attempt (timeout) and succeeds on retry. Ending `00` always fails, so after 3 retries the payout is reversed.
- **Duplicate payout:** a wallet credit with a payout reference that was already credited is blocked and logged as CRITICAL.
- **Reconciliation:** each Etiqa payout record is matched with the wallet credit that has the same reference. Missing credit or different amount creates a discrepancy. Sample data has one of each (`PO-251201-700001`, `PO-251203-700002`).

## Suggested video flow (10-15 min)

1. **Intro + architecture (1-2 min):** System Modules page, explain MVC layers and data flow.
2. **Kesava (M1, M2):** login as `ali`, submit claim. Login as `officer`, review claims, open flagged claim (fraud score), approve one, reject one. Login as `admin`, show Manage Users, unlock `chong`, Security Events.
3. **Raid (M3, M4):** as `ali`, add bank account (show name mismatch error), withdraw with OTP, track status timeline. As `officer`, approve and send to bank, show reject + refund.
4. **Ahmed (M5, M6):** as `ali`, wallet balance, history with filters, transaction detail. As `officer`, Payout Records, Run matching, open discrepancies, resolve one, Recon Report.
5. **Maha (M7, M8):** register new customer, MFA page, try opening `/wallet` before OTP (redirect), try `/admin/users` as customer (access denied). As `officer`, Credit eMoney, try same payout reference again (duplicate blocked). Failed Payouts: retry, reversal. Notifications, Audit & Change Log.
6. **Integration (1 min):** show one claim going all the way to bank credit and the audit log entries it created.
