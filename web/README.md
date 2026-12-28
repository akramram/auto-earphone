# Landing page (https://autoearphone.kurulabs.web.id)

Static files in `site/`, served by nginx on port 8090. The APK is not in git: copy the signed release APK to
`site/download/autoearphone-<versionName>.apk`, then update the version, size and SHA-256 in `site/index.html`.

```sh
docker compose up -d   # restart after editing nginx.conf
```

`./gradlew assembleRelease` signs with `~/keystores/autoearphone/keystore.properties`
(or `-Pautoearphone.signing=<file>`); without that file the release APK is unsigned.
