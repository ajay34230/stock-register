# Making a signed release

## Read this first

- Version 1.0.0 is signed with the owner's release key. Its certificate SHA-256 is `68316b48b6b349df3e789446f57ec867e8ba7b7a63537b4b67c1c3ae3bd4bc89`. Sign every update with that same key. Skip step 1 if you have it, and use its file name, alias and password in step 3.
- A debug APK is only for testing. It is signed with a debug key.
- The build settings give the two versions different IDs:

| Version | App ID | Name on the phone |
|---|---|---|
| Debug | `com.stockregister.app.debug` | XV Inventory (Debug) |
| Release | `com.stockregister.app` | XV Inventory |

- Because the IDs differ, the release app installs **beside** the debug app. It does not replace it and it starts empty. Move your data with a backup, as described in step 7.
- Android never updates an app with an APK that has the same ID but a **different signing key**. This happens when you change your release key, or when a debug APK was built on another computer. The only way forward is: back up inside the app, uninstall, install the new APK, restore.
- **Uninstalling deletes all data of that app.** Make a backup first, and check that the file is outside the app, for example in Downloads or on a computer.

## 1. Create your signing key (only once)

Run this on your own computer, in a private folder outside the project:

```
keytool -genkeypair -v -keystore stock-register.jks -alias stockregister -keyalg RSA -keysize 4096 -validity 10000
```

`keytool` comes with the JDK. It asks for a password and a name. With the default key type (PKCS12), the store password and the key password are the same.

## 2. Keep the key safe

- Keep the key file and password **outside source control**. This repository is public.
- Keep at least two copies in different safe places.
- If you lose the key or the password, you cannot update the installed app. You would have to uninstall and restore a backup.
- `.gitignore` already ignores `*.jks`, `*.keystore` and `keystore.properties`. Other names, such as `*.p12`, are not ignored.

## 3. Tell the build about the key

`app/build.gradle.kts` reads a file named `keystore.properties` in the top folder of the project, beside `settings.gradle.kts`. Create it with exactly these four names:

```
storeFile=/home/me/keys/stock-register.jks
storePassword=your password
keyAlias=stockregister
keyPassword=your password
```

- Use a full path for `storeFile`. A relative path starts from the top folder of the project.
- On Windows, write the path with `/`, not `\`.
- If the file exists, all four values are needed.
- If the file does not exist, the release build still runs but makes an **unsigned** APK, `app-release-unsigned.apk`. A phone will not install it.

Check that Git ignores the file. This command must print the file name:

```
git check-ignore keystore.properties
```

## 4. Set the version

For every new release, raise `versionCode` by at least 1 and change `versionName` in `app/build.gradle.kts`. They are now `1` and `1.0.0`. Android refuses to install a lower `versionCode` over a higher one.

If the database changed since the last release, raise its version and add a migration. Version 2 added the box size; `AppDatabase.MIGRATIONS` upgrades version 1 databases and backups. It never erases data to upgrade: without a migration, it fails to open instead.

## 5. Test and build

```
./gradlew testDebugUnitTest lintDebug
./gradlew assembleRelease
```

The signed APK is `app/build/outputs/apk/release/app-release.apk`. Code shrinking is off (`isMinifyEnabled = false`).

## 6. Check the APK

The tools are in the Android SDK folder `build-tools/36.0.0`.

```
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
aapt2 dump badging app/build/outputs/apk/release/app-release.apk
aapt2 dump permissions app/build/outputs/apk/release/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk
```

1. `apksigner` must print `Verifies`. The certificate must be yours, not `CN=Android Debug`. Compare its SHA-256 with the one from `keytool -list -v -keystore stock-register.jks`.
2. `badging` must show `com.stockregister.app` and the version that you set.
3. `permissions` must **not** list `android.permission.INTERNET`.
4. Write down the checksum and send it with the APK. On Windows use `certutil -hashfile app-release.apk SHA256`.

The checksum shows that a file was not changed or damaged. The certificate shows who signed it.

## 7. Install and move your data

1. In the old app, open **Settings** and tap **Back up everything**. Save the file outside the app. The file is **not encrypted**, so keep it private.
2. If the old app has the **same ID and a different key**, uninstall it now. If it is the debug app, leave it installed until step 5 is done.
3. Copy the release APK to the phone and open it, or run `adb install app-release.apk`. Android may ask you to allow installs from this source.
4. In the new app, open **Settings**, tap **Restore a backup**, choose the file, check the numbers and tap **Replace**. The app restarts.
5. Check some items, photos and an old label. Then tap **Check stock records** in Settings. It must say "All stock records are correct."
6. When everything is correct, uninstall the debug app if you had it.

A release signed with the **same key** and the same ID installs over the old one and keeps the data. Make a backup anyway.

Choose the language again if needed: it is not part of the backup.
