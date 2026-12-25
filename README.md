# Puddlewink

An offline video player for young children. It plays files from folders and video podcasts.

Open this folder in Android Studio, then run the `app` configuration. The first PIN is 2560.

From the command line, `ship.ps1` does all steps: lint, test, build, commit, push, and send the app file to an Orca chat if that script is on the PC.

```
.\ship.ps1 -CheckOnly         lint, test and build only
.\ship.ps1 "What changed"     all steps
```

It needs JDK 17 to 23, the Android SDK (platform 35), Node, and Python with Playwright.

The app has eight small games: four for age 2 and up, and four for age 4 and up. They work offline and use the voice of the phone.

Pictures in the games: Noto Emoji by Google (`assets/www/games/license.txt`).

Font: Baloo 2, SIL Open Font License (`assets/www/font-license.txt`).

This project is not affiliated with PBS or PBS KIDS.
