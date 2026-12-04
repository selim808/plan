# Day Tracker

A personal Android app for planning your day around when you wake up, with strategic buckets and goals.

- **Day / Week / Month / Year views.** H1–H16 are the 16 hours after your wake-up time, which you set per day.
- **10 buckets in 3 groups:** IQ (Islam, Quran) · BWRS (Business, Work, Reading, Studying) · GPDF (Gym, People, Donia, Family).
- **Goals:** strategic → tactical → operational, with progress rolling up from tasks.
- **Available / planned / done funnel** and a planned-vs-done chart for each bucket in every view.
- **Weekly review:** completion per day, slipped tasks, and reflection notes.
- **Light, Reading (beige) and Dark themes.**
- **Notifications:** task starting, task check-in (Done / Not yet buttons), and the Saturday weekly review. Each can be turned off in Buckets → Notifications, or per task with "Remind me".

## Claude
- **Send my week to Claude** (Buckets or Review tab) shares a text summary: buckets, goals with progress, this week's tasks, notes, and the task format Claude should reply with.
- In Claude, tap **Share** on the reply and choose **Day Tracker** (or copy it and use **Add tasks from Claude → Paste**). The app previews every task with its bucket, moves clashes to the next free slot, and adds them when you tap **Add**.
- **Copy Claude instructions** gives a Claude Project instruction text with your buckets, goals and the format.

Format Claude replies with:
```json
{"daytracker":1,"tasks":[{"title":"Strength training","bucket":"G","date":"2026-12-06","hour":2,"dur":60,
  "repeat":{"days":["Sun","Tue","Thu"],"until":"2026-12-31"},"goal":"Gym sessions"}]}
```
`bucket` is the bucket letter. The start is `hour` (H1–H16, optional `"half":true`) or `time` ("HH:MM"). `dur` is in minutes, in steps of 30. `repeat` and `goal` are optional.

## Your data
Stored only on the phone, in one file in the app's private storage (`files/data.json`). The app has **no internet permission**; reminders are scheduled on the phone with Android alarms.
Android Auto Backup copies it to your Google account. **Buckets → Export backup** saves an extra copy as a file.

## Install
Download `dist/DayTracker-1.0.apk` on your phone, open it, and allow "install unknown apps" when asked.

## Build
Requires JDK 17+ and the Android SDK (platform 34, build-tools 34).
```
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleRelease
```
Release signing reads `keystore.properties` (not in git). Keep the same key for every update, or Android will refuse to install the update over the old version.

## Code
- `app/src/main/assets/index.html`: the whole UI and logic.
- `MainActivity.java`: Android shell, backup export/import, back button, system bar colours.
- `Store.java`: the data file. `Scheduler.java` + `AlarmReceiver`/`ActionReceiver`/`BootReceiver`: reminders (one alarm at a time, re-set after reboot, update and clock changes).
