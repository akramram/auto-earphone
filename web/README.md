# Landing page (https://autoearphone.kurulabs.web.id)

Static files in `site/`, served by nginx on port 8090. The APK is not in git: copy the signed release APK to
`site/download/autoearphone-<versionName>.apk`, then update the version, size and SHA-256 in `site/index.html`.

The clay images in `site/img` are transparent stills of the video character, composed by `art/stills.tsx`: copy
it to `src/web.tsx` in a scratch copy of the FacelessStudio video project and render the stills from there.
The font (Plus Jakarta Sans, OFL) is self-hosted in `site/fonts`.

## New app version

- APK: `site/index.html` has the download path twice; version, size and SHA-256 once each (section `#unduh`).
- How-to screenshots: `python3 art/shots.py <shizuku> <pilih> <siap>` (full-screen shots; output size stays 540x585).
  Check the `alt` texts in `site/index.html` still describe them.
- The hero still and `og.png` show the app screen too: replace `public/app/app-nyala.png` in the scratch copy
  and render `hero` again.

```sh
docker compose up -d   # restart after editing nginx.conf
```

`./gradlew assembleRelease` signs with `~/keystores/autoearphone/keystore.properties`
(or `-Pautoearphone.signing=<file>`); without that file the release APK is unsigned.
