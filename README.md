# Goople Play - Open Source

Goople Play is an Android application store project.

This branch contains the Android application source code and development files.

## Project Goal

The goal is to develop an open-source Android application store and make its source code available to developers.

We also aim to publish Goople Play on F-Droid. Publication depends on F-Droid review and acceptance.

## Repository Branches

| Branch | Purpose |
|---|---|
| `main` | Application icons and user documentation. |
| `open-source` | Application source code and developer documentation. |

## Download the Source Code

Clone the open-source branch:

```bash
git clone -b open-source https://github.com/yonukitube/GooplePlay-Repository.git
cd GooplePlay-Repository
```

## Development Requirements

- Android SDK 35
- Minimum Android SDK 26
- Kotlin and Android Gradle support
- Compatible JDK
- Gradle
- Internet access for dependencies

## Application Information

| Setting | Value |
|---|---|
| Application ID | `com.yonukitube.goopleplay` |
| Version name | `2.0.0` |
| Version code | `4` |
| Minimum SDK | `26` |
| Target SDK | `35` |
| Compile SDK | `35` |

## Building the Application

Debug APK:

```bash
gradle :app:assembleDebug
```

Release APK:

```bash
gradle :app:assembleRelease
```

Unit tests:

```bash
gradle :app:testDebugUnitTest
```

APK output directory:

```text
app/build/outputs/apk/
```

## Dependencies

- Shizuku API 13.1.5
- Shizuku Provider 13.1.5

See the Gradle configuration files for dependency details.

## Modifying the Project

1. Clone the `open-source` branch.
2. Open the project in Android Studio.
3. Modify the source code.
4. Build the application.
5. Run the available tests.
6. Submit improvements through a pull request.

Please test changes before submitting them.

## Application Icons

Application icons are stored separately in the `main` branch:

[Open the icons branch](https://github.com/yonukitube/GooplePlay-Repository/tree/main)

Do not place application source files in the icon repository.

## F-Droid Publication Goal

We aim to make Goople Play available through F-Droid.

Before publication, the project must meet the relevant F-Droid requirements, including:

- Open-source licensing.
- Buildable source code.
- Verifiable source releases.
- Appropriate build metadata.
- Compliance with F-Droid inclusion policies.

F-Droid publication will be announced after official acceptance.

## Contributing

Contributions are welcome.

Please use the `open-source` branch as the base for application source-code contributions.

## License

This project is licensed under the MIT License.

See the `LICENSE` file for details.
