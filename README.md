# Happy Pharmacy Khata — Android

**An Android-based pharmacy management and accounting application with offline-first data handling and local Wi-Fi synchronization with the Happy Pharmacy desktop system.**

## Overview

Happy Pharmacy Khata is the Android application in the Happy Pharmacy ecosystem. It provides pharmacy-focused customer and supplier account management, financial ledgers, GST billing, invoice generation, reporting, and encrypted backups.

The Android application maintains its own local Room database and is designed to synchronize with the desktop web application's authoritative database over the pharmacy's local Wi-Fi network.

The system is designed to operate without cloud databases, paid APIs, or public internet exposure.

## Applications & Repositories

| Application | Repository |
|---|---|
| Android Application | [happy-pharmacy-App](https://github.com/AdityaChuhan-bot/happy-pharmacy-App) |
| Desktop Web Application | [happy-pharmacy-web](https://github.com/AdityaChuhan-bot/happy-pharmacy-web) |

The desktop application provides the central database and Wi-Fi Android Sync functionality. The Android application connects to that existing synchronization system through a shared REST API contract.

## Core Features

### 1. Dashboard
- Pharmacy financial overview
- Customer receivables and supplier payables
- Recent account activity
- Daily transaction information
- Synchronization status visibility

### 2. Customer Management
- Customer account creation and management
- Individual customer ledgers
- Credit entries
- Full and partial payment recording
- Account balance tracking

### 3. Supplier Management
- Supplier account management
- Supplier credit purchases
- Supplier payments
- Individual supplier ledgers
- Payable balance tracking

### 4. GST Billing & Invoices
- GST invoice creation
- Invoice history and preview
- PDF invoice generation
- Print and share functionality
- UPI QR code generation
- Invoice cancellation and reversal support

### 5. Financial Management
- Customer and supplier transaction records
- Financial reports
- Audit logs
- Append-only financial correction and reversal model
- Integer-based monetary calculations for accuracy

### 6. Messaging & Sharing
- WhatsApp sharing through Android intents
- SMS sharing through Android intents
- Predefined messaging templates
- PDF invoice sharing

### 7. Backup & Restore
- Encrypted `.hpkbak` backup files
- AES-256-GCM encryption
- PBKDF2-HMAC-SHA256 key derivation
- SHA-256 integrity verification
- Backup and restore functionality

### 8. Desktop Wi-Fi Synchronization

The Android application is designed to connect with the Happy Pharmacy desktop web application over the local pharmacy network.

Synchronization components include:

- QR-based desktop pairing
- Manual pairing fallback
- Automatic desktop discovery through mDNS/NSD
- HTTPS communication with certificate pinning
- Android Keystore-based credential protection
- Offline transaction queue
- Automatic background synchronization
- Manual synchronization controls
- Conflict detection and resolution
- Desktop IP-change recovery

### 9. Existing Data Migration

The application includes a guided migration workflow designed to transfer existing Android records to the desktop database.

It supports:
- Pre-migration encrypted backups
- Duplicate and conflict checks
- Resumable batch-based migration
- Migration reconciliation reports
- Explicit confirmation before switching to shared database mode

## Architecture

The Android application follows a local-first architecture.

| Component | Responsibility |
|---|---|
| Jetpack Compose | Android user interface |
| ViewModels | UI state and application logic |
| Room / SQLite | Local database and offline records |
| KhataRepository | Data access and synchronization integration |
| Retrofit | Desktop REST API communication |
| OkHttp | Network transport and TLS security |
| Moshi | JSON serialization |
| WorkManager | Persistent background synchronization |
| Android Keystore | Secure credential storage |
| CameraX | QR scanning |
| ZXing | QR code generation |

### Database Architecture

The Android application uses Room as its local database.

The desktop web application is intended to maintain the authoritative shared database.

Data is transferred through authenticated API requests. The SQLite database file is never shared directly over Wi-Fi.

### Synchronization API

The shared API uses the versioned `/api/v1` contract.

Its responsibilities include:

- Device pairing and authentication
- Customer and supplier synchronization
- Ledger transactions and reversals
- GST invoice synchronization
- Business settings synchronization
- Incremental change tracking
- Backup metadata
- Existing-data migration

## Security & Data Integrity

The application incorporates several data protection mechanisms:

- HTTPS-only desktop communication
- SHA-256 certificate pinning
- Private-LAN address validation
- Android Keystore credential encryption
- Redaction of sensitive credentials from logs
- Idempotency keys to prevent duplicate submissions
- Non-destructive Room database migration
- Append-only financial transaction corrections
- Encrypted local backup and restore

All monetary values use integer paise, while percentage rates use integer basis points. This avoids floating-point inaccuracies in financial calculations.

## Requirements

| Requirement | Configuration |
|---|---|
| Platform | Android |
| Minimum Android SDK | 24 |
| Target Android SDK | 36 |
| Compile SDK | 36.1 |
| Language | Kotlin |
| UI Framework | Jetpack Compose |
| Database | Room / SQLite |
| Build System | Gradle |
| Desktop Connectivity | Local Wi-Fi |

## Local Development Setup

1. Clone the repository:

   ```bash
   git clone https://github.com/AdityaChuhan-bot/happy-pharmacy-App.git
   ```

2. Open the project in Android Studio.

3. Allow Gradle to synchronize the project and download its dependencies.

4. Connect an Android device or start an emulator.

5. Build the debug APK:

   **Windows:**
   ```powershell
   .\gradlew.bat assembleDebug
   ```

   **Linux / macOS:**
   ```bash
   ./gradlew assembleDebug
   ```

6. The generated debug APK is expected at:

   ```text
   app/build/outputs/apk/debug/app-debug.apk
   ```

## Development Status

The Android codebase contains the core pharmacy management modules and the architecture for desktop synchronization, secure pairing, offline operations, and data migration.

The desktop backend must implement the matching `/api/v1` contract for complete end-to-end synchronization.

Production readiness should be established through successful builds, automated tests, real-device Wi-Fi pairing, synchronization, migration, and financial reconciliation.

## Project Principles

- Local-first data management
- No mandatory cloud infrastructure
- No paid API dependencies
- Financial data integrity
- Secure local network communication
- Reliable offline operation
- Preservation of existing pharmacy records

---

**Happy Pharmacy Khata**

*One pharmacy management ecosystem. Android and desktop.*
