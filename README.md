# Sandhyā Alarm

An Android alarm app that rings at eleven points of the day, each with its own sound and a shloka from the Rāmāyaṇa, Mahābhārata or Bhāgavata on the ringing screen.

| | Event | Formula (same as ghatika-clock.web.app) |
|---|---|---|
| a | Brāhma-muhūrta | night 13/15 (night = yesterday's sunset → today's sunrise, 15 muhūrtas) |
| b | Prātaḥ-sandhyā begins | night 14/15 |
| k | Prātar-arghya uttama-kāla ends | halfway between (b) and sunrise |
| c | Sunrise | sun's centre at −⅓°, no refraction |
| d | Prātaḥ-sandhyā ends | day 4/15 (day = sunrise → sunset) |
| e | Mādhyāhnika-sandhyā begins | day 5/15 |
| f | Dina-madhya | day 1/2 |
| g | Mādhyāhnika-sandhyā ends | day 13/15 |
| h | Sāyaṃ-sandhyā begins | day 14/15 |
| i | Sunset | sun's centre at +⅓° |
| j | Sāyaṃ-sandhyā ends | next night 1/15 |

The site computes these in the browser with a modified SunCalc. `SunCalc.kt` and `Timings.kt` are a direct port, so the app works offline. `TimingsTest.kt` checks the app against values read from the site for Hyderabad, Delhi and Bengaluru.

## How it behaves

- Every alarm rings a chosen number of minutes **before** the event's actual time: 0–5 per event, default 1, set with the *Ring before* selector. The main screen and the ringing screen show the actual time.
- Each alarm is one-shot. Once it has rung it is never scheduled again.
- Each night just after midnight, and after every alarm, the app plans the rest of today and all of tomorrow for the saved location. It also re-plans after a reboot, a time-zone change or an app update.
- Every event can be switched off, and each event has its own sound: a system alarm or ringtone, any audio file on the phone, the default, or silent.
- While an alarm rings, a full-screen page shows the event name as the title, then the shloka, its source and a short meaning. The alarm stops on **Stop** or after the ring duration you set.
- The location comes from the phone's approximate location whenever you open the app, or you can enter it manually. With **Follow my location (hourly)** switched on (on by default; on first launch it explains and asks for location access "Allow all the time"), the app checks the location every hour on the hour and, if you have moved more than 10 km, recalculates the timings and reschedules the alarms. With it off, open the app once after travelling to update the location.

- **Language:** the shloka, the event names and the meaning are shown in the chosen language: English (IAST), Hindi, Marathi, Telugu, Kannada, Tamil, Malayalam, Gujarati, Bengali or Odia. By default the app picks it from the state of your location: Telugu for Andhra Pradesh and Telangana, Kannada for Karnataka, Tamil for Tamil Nadu, and so on. Elsewhere in India it uses Hindi, and outside India it uses English. You can change it under *Language of shlokas*. The shlokas are stored once in Devanagari and converted to each script by `Transliterator` in `Lang.kt`. Tamil uses superscript numbers for aspirated and voiced consonants (க² க³ க⁴), as Tamil editions of Sanskrit do.

Shlokas and their meanings live in `app/src/main/assets/shlokas.json`. You can edit them there before building. Have a native speaker review the meanings before release.

## Building

**Android Studio (easiest):** open this folder, wait for Gradle sync, connect your phone with USB debugging on, and press Run. For a Play upload use *Build → Generate Signed App Bundle*.

**GitHub Actions:** push this folder to a GitHub repo. Every push to `main` runs the tests and builds a debug APK. Once the signing secrets below are set, it also builds a signed `.aab` for Play. Download both from the run's **Artifacts**.

Create an upload key once and keep it safe; you need the same key for every future update:

```
keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
base64 -i upload.jks | pbcopy        # macOS: copies the keystore as text
```

Then, in the repo, go to *Settings → Secrets and variables → Actions* and add these secrets: `KEYSTORE_BASE64` (the copied text), `KEYSTORE_PASSWORD`, `KEY_ALIAS` (`upload`) and `KEY_PASSWORD`.

## Publishing on Google Play

1. Create a developer account at play.google.com/console ($25 one-time, with identity verification).
2. Choose **Create app**: name *Sandhyā Alarm*, type App, Free.
3. Upload the `.aab` to **Testing → Internal testing** and install it from the tester link to try it.
4. New *personal* developer accounts must then run a **closed test with at least 12 testers for 14 days** before they can apply for production access.
5. Fill in **App content**:
   - **Privacy policy:** host `docs/privacy.html`. GitHub Pages works: *Settings → Pages → main branch, /docs*.
   - **Data safety:** approximate location is used on the device only, and nothing is collected or shared.
   - **Background location (`ACCESS_BACKGROUND_LOCATION`):** declare the optional *Follow my location (hourly)* feature: keeps alarm times correct while travelling; on by default but only active after the user grants it, explained in-app before asking. Play asks for a short video of the in-app explanation and the permission screen.
   - **Exact alarm permission (`USE_EXACT_ALARM`):** declare that the app's core function is an alarm clock.
   - **Full-screen intent:** declare it as an alarm app.
   - **Foreground service (media playback):** explain that the service plays the alarm sound while it rings. Play asks for a short video showing an alarm ringing.
   - Content rating questionnaire, target audience (18+ is simplest) and ads (none).
6. **Store listing:** use `store/icon-512.png`, `store/feature-graphic-1024x500.png`, at least 2 phone screenshots, and the text in `store/listing.txt`.
7. When the closed test is done, promote the release to **Production**.

## Testing checklist on a phone

- Set the location, then compare today's times on the main screen with ghatika-clock.web.app.
- Set a sound for one event, use *Test this sound*, then temporarily change the phone's clock to a minute before the event and check that it rings, shows the shloka, and that **Stop** works with the screen locked.
- Reboot the phone and check that the next alarm still appears in the status bar.
