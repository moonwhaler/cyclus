# Changelog

Version scheme: `major.minor.patch`. Android `versionCode` only ever goes up, by 1 per release; the public 1.0.0 starts
at 10200 (internal test builds before it reached 10101).

## 1.3.0 — 2026-12-10

### New
- **Medicines:** keep a list of your own medicines in Settings › More › My medicines, each with its name and strength
  and an optional type. Medicines you take as needed are ticked in the log, with a long press for more than one dose,
  and can be quick picks on Today. Medicines you take every day count as taken from their start date; untick a day you
  missed. Change the dose, stop or archive a medicine and keep its history. Backup files include your medicines.
  Medicines never change predictions.
- **Medicines in Insights and the calendar:** days and doses per cycle, missed days, and the medicines of each day.
- **Medicines in the Doctor Visit Pack:** a new section, on by default, where you choose each medicine. Medicines for
  mood start unticked.
- **Privacy policy** in English and German, linked from About and from the Health Connect permission screen.

## 1.2.0 — 2026-11-25

### New
- **Three more languages:** Polish, Czech and Croatian. Choose one in Settings › Language or follow your phone's
  language.
- **Doctor Visit Pack in nine languages.**

### Improved
- Screen titles no longer break inside a word.
- Erasing everything: the confirmation word can be typed without accents.

## 1.1.0 — 2026-11-24

### New
- **Four more languages:** French, Spanish, Portuguese and Italian, alongside English and German. Choose one in
  Settings › Language or follow your phone's language; phones set to other languages get English.
- **Doctor Visit Pack in six languages:** create the PDF in the language your doctor reads.
- **About Cyclus › License:** Cyclus is free software under the GNU GPL 3.0; the notice and the full license text are
  in the app.

### Improved
- Cleaner line breaks in long words and headings, in every language.

### Fixed
- **Health Connect:** entries for today, such as your morning temperature, are now written right away. Before, a value
  logged before noon could stop the sync to Health Connect until noon.

## 1.0.0 — 2026-11-23

The first release of Cyclus for Android: a private cycle tracker that keeps everything on your device.

### Track and understand
- **Today:** cycle ring with an explanation, your status, today's log, what's coming up and the week at a glance.
- **Make Today yours:** reorder, hide and add cards; large or compact ring. Optional cards: cycle vs. usual, temperature curve, mood & energy, questions for your doctor and your current cycle phase.
- **Quick picks:** up to 8 symptoms, feelings or tags in one tap.
- Log, calendar, insights, your patterns and a 7-day outlook.
- Trying-to-conceive mode with an estimated fertile window and an LH test plan.

### Privacy
- No account, no servers, no tracking. Cyclus has no internet access.
- Your data is encrypted on your device; optional app lock with biometrics or a Cyclus PIN.
- Privacy Center: see where your data is and erase everything at any time.

### Your data
- Encrypted backup file you can import again, also on a new phone.
- Encrypted device backup and restore.
- Doctor Visit Pack: a PDF summary for your appointment, in German or English, including your questions.
- Health Connect: import data and, if you like, write your entries.

### Look and feel
- Colour themes including Material You, dark theme, tablets and foldables.
- Widgets, a Quick Settings tile and discreet reminders (off until you turn them on).
- German and English.

Requires Android 10 or newer. Cyclus is not for birth control and is not a medical device; predictions are estimates.
