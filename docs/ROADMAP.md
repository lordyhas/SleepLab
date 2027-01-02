# SleepLab Roadmap

Each phase ships as its own branch + PR, is tested on a physical device, and only then do we start
the next one. Tick the boxes as items land on `main`.

Legend: **DB** = needs a Room migration · **Test** = what to check on the phone before merging.

---

## Phase 1 — Foundations (`feat/foundations`) ✅ merged in #6

Goal: make data safe to keep, and make every night editable, before adding anything that changes the schema.

- [x] **Real Room migrations** — export schemas to `app/schemas/`, drop `fallbackToDestructiveMigration`
      for v2+, add `MIGRATION_2_3`, plus an instrumented migration test.
- [x] **Per-night detection settings** (DB) — store `thresholdDb` and `noiseFloorDb` on each session;
      Session detail draws the threshold that was actually used that night.
- [x] **Delete a night** — from Session detail, with confirmation; removes its events and samples.
- [x] **Night notes** (DB) — free-text note per night, editable from Session detail.
- [x] **Morning rating** (DB) — 1–5 "How did you sleep?" prompt on Home after a night, also editable
      in Session detail.
- [x] **Room calibration** (pulled forward from Phase 2) — measure room noise for the first 30 s of
      each night, set threshold = noise floor + margin; "Auto" toggle with manual override.

**Test:** upgrade over the current build keeps old nights · start a night → "Calibrating" for ~30 s,
then room noise + threshold shown · stop → Session detail shows that night's threshold · add note,
rate, delete.

## Phase 2 — Detection quality (`feat/detection`) ✅ merged in #8

Goal: fewer false positives (talking, traffic, TV).

- [x] **Frequency filter** — band-pass / FFT energy check focused on the low band where snoring sits
      (roughly 60–500 Hz) instead of broadband RMS only.
- [x] **Breathing-rhythm check** — an event only counts as snoring when bursts repeat at a breathing
      cadence (about every 3–6 s); lone loud noises are ignored.
- [x] **Adaptive floor** — slowly re-estimate the noise floor during the night (heating, fan turning on).
- [x] **New snore score** — % of night snoring weighted by loudness above the floor (0–100), replacing
      `(avgDb + maxDb) / 2`. Keep the old value for existing nights.
- [x] **Unit tests** for the detector using synthetic signals (tone, noise, rhythmic bursts).

**Test:** a night with TV/talking in the room before sleep produces far fewer events than before.

## Phase 3 — Audio clips (`feat/audio-clips`) ✅ merged in #7

Goal: let users *hear* their snoring — the feature that makes this kind of app convincing.

- [x] **Clip capture** (DB) — ring buffer keeps the last ~5 s; on a detected event save ~10 s
      (before + after) as AAC/M4A in app-private storage, linked to the event.
- [x] **Playback** in Session detail (tap an event or a point on the timeline).
- [x] **Privacy controls** — off by default, opt-in screen, auto-delete after N days, "Delete all clips",
      storage used shown in settings. Update the mic permission wording.
- [x] **Limits** — max clips per night (keep the loudest), so storage stays bounded.

**Test:** clips play back, survive app restart, are deleted by auto-delete and by deleting the night.

## Phase 4 — Bedtime UX (`feat/bedtime`) ✅ merged in #10

- [x] **Start delay** — 0 / 10 / 15 / 30 min before detection starts (falling-asleep time).
- [x] **Auto-stop** — stop at a chosen time or after a max duration (also fixes the 10 h wake-lock cap).
- [x] **Bedtime reminder** — daily notification at a chosen time (exact alarm not required).
- [x] **Charger check** — warn on start if not charging and battery is below ~50 %.
- [x] **Quick Settings tile** to start/stop tracking; optional home-screen widget later.

**Test:** delayed start doesn't log events during the delay; auto-stop saves the night correctly.

## Phase 5 — Insights (`feat/insights`) ✅ merged in #9

- [x] **Factors** (DB) — tag a night with factors (alcohol, late meal, congestion, back sleeping,
      exhausted, custom). Picked at start or in the morning prompt.
- [x] **Factor impact** — like treatment impact: avg snoring with vs. without each factor (needs ≥ 3
      nights each side before showing).
- [x] **Trends** — week / month toggle on Analytics; calendar heatmap of nights.
- [x] **Rating vs. snoring** — does a quieter night line up with a better morning rating?

## Reliability (`fix/reliability`) ✅ merged in #11

Goal: a night is never lost or silently empty.

- [x] **Interrupted nights** — a night left open by a killed process is closed at the next app start
      from what was recorded (or dropped if under 1 min).
- [x] **Microphone failures** — a microphone that can't be opened, or dies mid-night and won't come
      back, ends the night and tells the user instead of recording silence.
- [x] **Battery optimisation hint** — card on the Tracking tab pointing to the system page.

**Test:** start a night, force-stop the app after 2 min, reopen → the night is in the history ·
the battery card opens the app's system page and disappears once set to "Unrestricted".

## Night screen (`feat/night-screen`)

- [ ] **Night screen** — black, dimmed clock that takes over 30 s after the phone is put down during
      a night, also shown over the lock screen (clock, stop and "open app" only). Setting to turn
      the automatic switch off.

**Test:** start a night, leave the phone 30 s → dark clock · lock, wake the phone → clock over the
lock screen, no unlock · "Open SleepLab" asks for the unlock · stop from the night screen saves the night.

## Release 1.0 — first official version (`chore/release`)

- [x] **Release signing + CD** — signing config read from an untracked `keystore.properties` or CI
      secrets; `.github/workflows/release.yml` builds and publishes a GitHub Release when a commit
      lands on `production`.
- [x] **Release keystore** — create it, add the four repository secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), create the
      `production` branch.
- [ ] **R8** — code + resource shrinking on, ProGuard rules checked on a real night.
- [ ] **Version** — settle `versionName` / `versionCode`, tag the release.
- [ ] **Device validation** — several full nights on the release build, including an upgrade over
      an older install (old nights must survive).
- [ ] **Store requirements** (if published on Google Play) — hosted privacy policy, microphone
      foreground-service declaration, onboarding (see Phase 7).

## UX redesign — after the first real-night test

Goal: the app answers "how did I sleep last night?" first, instead of showing raw detector output.
Found by walking through 1.0.2 on the phone after a full night. Three PRs, in this order. None
needs a DB migration: episodes are computed from the existing `snore_events`.

### Fixes (`fix/ux-basics`)

- [ ] **Opaque top bar** — Session detail's `TopAppBar` is transparent, so rows scroll under the
      title; tab screens also scroll under the status-bar clock. Add a scrim or solid bar.
- [ ] **"Last night" label** — Home shows a night from three days ago as "Last Night"; show the
      real date ("Sun 15 Nov") unless it really is last night.
- [ ] **Short nights out of stats** — nights under ~1 h (tests, false starts) are kept and listed
      but left out of averages, "Best night" (currently 0 min) and average time in bed.
- [ ] **Chart axes** — the night timeline scales to the night's own levels (not a fixed 80 dB top);
      "dB SPL" becomes "level" (values are relative, not calibrated); the Nights chart doesn't
      repeat a date label when two nights share a day.

**Test:** scroll Session detail → no text under the title · a 1-min test night doesn't change the
Overview numbers.

### Night report (`feat/night-report`)

- [ ] **Snore episodes** — group snores less than ~60 s apart into episodes ("01:03–01:38 ·
      35 min · peak 44 dB"), pure and unit-tested. Session detail lists episodes; the per-breath
      event list is collapsed behind "Show all snores".
- [ ] **Report layout** — top: score, verdict, snoring minutes and % of the night; then the
      timeline with episodes highlighted; then the episode list (▶ when a clip exists); morning
      rating and note; factors show only the selected ones plus "Edit"; avg/min/max dB move to a
      collapsible "Technical details".
- [ ] **Clips nudge** — after the first recorded night, offer to turn snore recordings on (still
      opt-in) so episodes can be played back.

**Test:** the 15 Nov night shows a handful of episodes instead of 259 rows · tapping ▶ on an
episode with a clip plays it.

### Navigation (`feat/navigation`)

- [ ] **Tonight tab** (merges Home + Tracking) — evening: treatment, factors, one Start button;
      during a night: the live view; morning: last night's report card with the rating prompt on top.
- [ ] **Nights tab** — history list + calendar, each night opening its report (moved out of
      Analytics).
- [ ] **Trends tab** — charts, insights, treatment comparison and treatment management.
- [ ] **Settings** — detection, recordings and bedtime settings move behind a gear icon in the
      header, out of the Treatments tab.
- [ ] Launch actions (reminder, Quick Settings tile) route to the Tonight tab.

**Test:** one Start button in the app · the morning after a night, opening the app shows that
night's report and rating first · reminder and tile still start a night.

## Phase 6 — Sharing (`feat/reports`)

- [ ] **PDF report** for a chosen period: nights, trend chart, treatment/factor comparison.
- [ ] **CSV export** of sessions and events.
- [x] **Backup** — automatic backups to a folder the user picks, kept after an uninstall; restore and
      delete from Settings (`feat/backup`).
- [ ] **Breathing-pause hints** (research spike first) — flag long silences between snores as
      "worth discussing with a doctor". Never presented as a diagnosis.

## Phase 7 — Quality & polish (ongoing, `chore/*`)

- [x] CI — unit tests and lint on every PR (`.github/workflows/ci.yml`).
- [ ] Unit tests for `AnalyticsViewModel` math and `SettingsRepository.resolveTreatmentId`.
- [ ] Onboarding (3 screens: what it does, mic/privacy, phone placement).
- [ ] In-app language switch (EN/FR via `localeConfig`).
- [ ] Baseline profile / startup performance check; lint clean.
