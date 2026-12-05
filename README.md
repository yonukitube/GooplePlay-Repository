![Logo](logo.png)
GooplePlay

A GitHub-Powered Android Application Store

Version: 1.2.5
Version Code: 3
Package Name: "com.yonukitube.goopleplay"

GooplePlay is an Android application store that uses GitHub as its catalog, application submission, and distribution infrastructure.

It provides a simple interface for discovering applications, searching the catalog, inspecting APK information, installing applications, managing installed applications, and submitting new applications through GitHub Pull Requests.

Unlike traditional application stores, GooplePlay uses GitHub repositories, JSON catalogs, branches, and Pull Requests to manage its application ecosystem.

---

📱 1. Getting Started

Installing GooplePlay

1. Download the GooplePlay APK from the project's Releases or official distribution source.
2. Open the downloaded APK on your Android device.
3. Follow Android's installation prompts.
4. Launch GooplePlay.

Once launched, GooplePlay attempts to connect to its GitHub-hosted application catalog.

You can browse available applications without connecting your GitHub account.

---

🔑 2. Connecting Your GitHub Account

GitHub connection is primarily required when submitting applications to the store.

Connecting GitHub

1. Open GooplePlay.
2. Open the three-dot menu (⋮).
3. Select Connect GitHub.
4. Follow the GitHub Device Authorization instructions displayed by the application.
5. Open the official GitHub verification page.
6. Enter the verification code displayed in GooplePlay.
7. Approve the authorization request.
8. Return to GooplePlay.

The application completes the authentication process and securely stores the authorized session using Android's supported secure storage facilities.

When connected, the GitHub connection status is updated.

Setting Up the GooplePlay GitHub App

GitHub authentication and GitHub App installation are two separate steps.

To enable repository submissions:

1. Connect your GitHub account.
2. Open the three-dot menu.
3. Select Set up GitHub App.
4. GitHub opens the official GooplePlay installation page.
5. Select your GitHub account.
6. Grant GooplePlay access to the required repository.
7. Return to the application.

This setup allows GooplePlay to submit catalog changes through GitHub.

Important: Connecting your GitHub account alone does not automatically install the GitHub App. Both steps may be required for application submissions.

---

⚙️ 3. Setting Up Shizuku

Shizuku provides the privileged Android operations used by GooplePlay for installing and managing applications.

Setup Instructions

1. Install Shizuku from its official distribution source.
2. Start the Shizuku service using a supported activation method.
3. Open GooplePlay.
4. Open the three-dot menu (⋮).
5. Select Shizuku.
6. Grant the requested permission.
7. Wait until the installer service connects.

Once connected, GooplePlay can use Shizuku for supported application management operations.

Shizuku must remain active for operations that depend on it.

---

🔍 4. Browsing Applications

The main screen displays applications available in the GooplePlay catalog.

Each application card can display:

- Application icon.
- Application name.
- Available version.

Searching for an Application

1. Locate the search field above the application list.
2. Tap the search field.
3. Type the application name.
4. The list filters automatically as you type.

Clear the search field to display the full catalog again.

Refreshing the Catalog

1. Open the three-dot menu (⋮).
2. Select Refresh.
3. GooplePlay retrieves the latest application catalog from GitHub.

---

🎨 5. User Interface and Visual Design

GooplePlay features a dark, OLED-inspired interface.

Main Screen

The interface includes:

- Deep black background.
- Animated ambient blue, purple, and cyan glow effects.
- Dark translucent application cards.
- Rounded application cards and search field.
- White application names and interface text.
- A clean search interface.
- A compact three-dot menu for application actions.

Application Details Screen

The application details screen uses the same animated ambient background as the main screen.

It includes:

- Application icon.
- Application name.
- Version information.
- Installation status.
- Rounded blue action buttons.
- Back navigation.

The background animation uses a native Android custom view and runs smoothly while the application is active.

---

📦 6. Viewing Application Details

Tap any application card to open its details page.

Before opening the details page, GooplePlay checks the application's download link.

The link verification system distinguishes between:

- Valid download links.
- Missing or unavailable links.
- Temporary connection or server errors.

An application is not removed from the catalog merely because a temporary connection error prevents verification.

The details page displays information about the selected application and checks whether it is already installed.

Depending on the installation state, GooplePlay displays the appropriate actions.

---

⬇️ 7. Installing Applications

Before installing applications, make sure Shizuku is running and connected.

Installation Process

1. Open the application's details page.
2. Wait for the installation status check.
3. If the application is not installed, the Install button appears.
4. Tap Install.
5. Review the external APK installation warning.
6. Confirm Download & Install.
7. GooplePlay downloads the APK.
8. A circular progress indicator displays the download progress.
9. The downloaded APK is passed to the Shizuku installer service.
10. Wait for the installation result.

After successful installation, GooplePlay updates the available actions.

Download Progress

GooplePlay uses a custom circular progress indicator around the application icon.

The indicator represents the actual downloaded file size when the server provides the required content-length information.

Canceling a Download

GooplePlay supports canceling an APK download before installation begins.

1. Start downloading an application.
2. The Install button changes to Cancel.
3. Tap Cancel to stop the download.
4. GooplePlay stops the active download.
5. The temporary APK file is deleted.
6. The installation process is not started.

Once the actual installation process begins, the download cancellation action is no longer available.

---

📲 8. Managing Installed Applications

When GooplePlay detects that an application is already installed, it displays additional actions.

Open an Application

1. Open the application's details page.
2. Tap Open.
3. GooplePlay requests the Shizuku installer service to launch the installed application.

Uninstall an Application

1. Open the application's details page.
2. Tap Uninstall.
3. Review the confirmation dialog.
4. Confirm the operation.
5. GooplePlay requests the uninstall operation through Shizuku.

After successful uninstallation, GooplePlay refreshes the installation state.

---

🚀 9. Adding a New Application to GooplePlay

One of the most interesting features of GooplePlay is its automated GitHub submission system.

You can submit an application without manually editing the repository's JSON catalog.

Requirements

Before submitting an application, make sure:

- You have connected your GitHub account.
- The GooplePlay GitHub App has the required repository access.
- You have a direct APK download URL hosted on GitHub.

Step 1: Open the Submission Page

1. Launch GooplePlay.
2. Open the three-dot menu (⋮).
3. Select Add App.
4. Enter the direct APK download URL.

Step 2: APK Inspection

GooplePlay downloads the APK temporarily and inspects its application metadata.

It extracts information such as:

- Original package name.
- Application version.
- Application icon.

The application can then offer a custom display name.

Changing the display name does not modify the original APK or its internal package name.

Step 3: Submit the Application

After reviewing the extracted information, submit the application.

GooplePlay automatically performs the GitHub operations:

1. Reads the latest commit from the original repository.
2. Creates a new submission branch.
3. Retrieves the latest catalog.
4. Adds the new application entry.
5. Uploads the application icon when available.
6. Commits the changes.
7. Creates a Pull Request.

Step 4: Pull Request Review

The submission is not automatically published to the official catalog.

Repository maintainers can review the Pull Request and decide whether to merge it.

Once merged, the new application becomes available through the catalog.

---

🧩 10. How GooplePlay Works Behind the Scenes

GooplePlay uses GitHub as the foundation of its application management system.

Feature| Implementation
Application catalog| GitHub-hosted JSON
Application icons| GitHub repository files
Application submissions| GitHub Pull Requests
Submission branches| Git branches
Catalog history| Git commits
Developer authentication| GitHub Device Flow
Repository authorization| GitHub App
APK inspection| Android Package Manager
APK installation| Shizuku
Application launching| Shizuku
Application removal| Shizuku
Download progress| Custom Android progress view
Ambient background| Native Android custom view

Why This Architecture?

Traditional app stores often require dedicated backend servers, databases, and custom submission infrastructure.

GooplePlay takes a different approach by combining existing GitHub features into an application distribution workflow.

GitHub provides repository storage, version history, branch management, authentication, and Pull Request review.

This makes it possible to build a lightweight application catalog and submission platform around infrastructure that already exists.

---

🔐 11. Security and Important Notes

GooplePlay includes several safeguards for its APK download and submission workflows.

- Download links are validated before downloading.
- HTTPS and supported GitHub hosting domains are checked.
- APK redirects are validated.
- APK downloads have a maximum size limit of 200 MB.
- Package names are inspected and validated.
- Temporary APK files are cleaned up after processing.
- Canceling a download removes its temporary APK file.
- Submitted APK files are not modified or re-signed.
- New catalog submissions go through Pull Request review.
- Shizuku operations require the appropriate user permission.
- Installation requires explicit user confirmation.

Important Security Notice:

GooplePlay does not independently verify the safety of external APKs or the identity of their developers.

APK metadata inspection does not guarantee that an application is safe.

External APK downloads are outside F-Droid's review process and should only be installed when you trust their source.

Always review installation warnings before proceeding.

---

🛠 12. Technologies

GooplePlay is built using:

- Kotlin
- Native Android SDK
- Gradle
- Android Package Manager
- GitHub REST API
- GitHub App integration
- GitHub Device Flow
- JSON
- Shizuku API
- Android UI Framework
- Android Graphics and Animation APIs

The application uses native Android components for its interface and background animation without requiring an additional UI framework.

---

🎯 13. Project Vision

GooplePlay explores a different approach to Android application distribution.

Instead of building another traditional app store backend, it transforms GitHub's existing development infrastructure into an application catalog and submission ecosystem.

The project aims to make it easier for independent developers to contribute applications and for users to discover and install them through a straightforward Android interface.

GooplePlay is also an experiment in using GitHub as more than just a source-code hosting platform: it becomes part of the application distribution workflow itself.

---

📌 Project Information

Property| Value
Project| GooplePlay
Current Version| 1.2.5
Version Code| 3
Package| "com.yonukitube.goopleplay"
Platform| Android
Main Language| Kotlin
Minimum Android Version| Android 8.0 (API 26)
Repository| https://github.com/yonukitube/GooplePlay-Repository
Catalog| "catalog/apps.json"
License| MIT

---

This project is even harder than i.Tube — and I'm ready for anything, even if Google decides to sue me That's why I wouldn't be surprised if you called me a crazy Pro Max 🙂
