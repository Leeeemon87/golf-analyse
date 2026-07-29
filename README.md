# Golf Analyzer

Golf Analyzer is an Android + local backend application for golf swing analysis.

The Android app is the frontend. It lets the user select a swing video, choose a professional reference player, send the video to a local backend, then review detected swing positions with side-by-side comparison images and advice.

The backend runs on your computer. It receives the uploaded video, detects pose frames, aligns the user's swing to the selected professional reference sequence, scores biomechanics, and returns the analysis to the Android emulator.

## Latest Improvement Summary

- Unified the launch screen and downstream analysis pages around a golf-green visual system (`#2E7D32`, `#1B5E20`, `#4CAF50`, and `#E8F5E9`) instead of mixing blue-purple and green controls.
- Moved the complete result experience into one continuous full-page scroll, so the score summary, tempo, confidence, chart, P01-P12 storyboard, and bottom actions remain discoverable.
- Expanded phase-level scoring separation and reliability diagnostics so results no longer collapse around one narrow score band.
- Kept the backend `totalScore` authoritative across result, history, comparison, baseline, training-plan, and exported-report views.
- Added persistent history, dual-session comparison, personal baseline, targeted training plans, privacy-safe report preview, and professional-reference import workflows.
- Verified the current Android build with 29 unit tests across six suites and an emulator-based end-to-end interaction pass.

Uploaded user swing videos are now retained by the backend in `backend/assets/uploaded_videos/user_swings/`. Imported professional reference videos/images are retained in `backend/assets/pro_refs/<player_slug>/source_media/`.

## Current Features

- Android frontend built with Kotlin, CameraX preview, ViewBinding, RecyclerView, and Glide.
- In-app swing recording with a 20-second limit and automatic upload for analysis.
- Local FastAPI backend for video analysis.
- Emulator-to-host backend connection through `http://10.0.2.2:8000`.
- Dynamic swing positions based on the selected professional reference sequence.
- Swing tempo analysis with backswing/downswing duration, tempo ratio, a separate rhythm score, and actionable transition advice.
- Score reliability summary with input confidence, professional-reference coverage, phase consistency, four component averages, and strongest/weakest swing positions.
- Interactive 12-position score chart with a fixed 0-100 scale, exact phase ordering, average line, strongest/weakest markers, and tap-through to phase details.
- Personal baseline on every comparable result: same-pro recent-five average, change from recent level, historical rank, and personal-best detection using only earlier local sessions.
- One-tap shareable text report containing score reliability, personal baseline, tempo, ordered phase scores, and training priorities without attaching videos, images, cache paths, or backend addresses.
- Rory McIlroy default 12-position reference sequence from local assets.
- Local professional reference image support for:
  - Rory McIlroy
  - Tiger Woods
  - Nelly Korda
  - Annika Sorenstam
  - Stuart Appleby
  - Ernie Els
  - Tommy Fleetwood
  - Adam Scott
  - Justin Rose
- Side-by-side detail view: user's frame on the left, pro reference on the right.
- Two professional reference import modes: eight-frame sequence image import and pro swing video parsing.
- Local last-analysis cache, so the previous result can be reopened without sending the video again.
- Analysis history for up to 20 swing sessions, with score, grade, player, time, and result reopening.
- Dual-metric history trend chart for posture score and tempo score, with tempo ratio shown on every new session.
- Select any two history sessions for side-by-side frames, phase score changes, and training priorities.
- Two-session comparisons include tempo score/ratio changes, an interactive same-phase dual-line chart, largest improvement/decline markers, and a warning when different professional references make direct progress judgment unreliable.
- Generate a personalized post-analysis training plan with weak-phase drills, target scores, a persistent completion checklist, and a five-minute focus timer.
- Runtime remote image downloads are disabled. Pro reference images are loaded from local files only.

## Project Structure

```text
golf2/
  app/                         Android app
  backend/                     FastAPI analysis backend
    app/main.py                Backend API and analysis pipeline
    assets/pro_refs/           Local pro reference images
    tools/import_pro_reference.py
    requirements.txt
  gradle/                      Gradle wrapper files
  README.md
```

A project-specific Chinese introduction to the development environment, Android libraries, backend tools, model runtime, testing stack, and version-control workflow is available at `reports/development_tools_zh.md`.

## Backend Setup

From PowerShell:

```powershell
cd C:\Users\Administrator\AndroidStudioProjects\golf2
python -m venv .venv
.\.venv\Scripts\activate
python -m pip install --upgrade pip
pip install -r backend\requirements.txt
```

Start the backend:

```powershell
python -m uvicorn backend.app.main:app --host 0.0.0.0 --port 8000 --reload
```

The backend is ready when you see:

```text
Uvicorn running on http://0.0.0.0:8000
Application startup complete
```

The Android emulator reaches the host backend at:

```text
http://10.0.2.2:8000
```

## Android Setup

Open this folder in Android Studio:

```text
C:\Users\Administrator\AndroidStudioProjects\golf2
```

Then:

1. Let Gradle Sync finish.
2. Start an Android emulator.
3. Make sure the backend is running.
4. Run the `app` configuration from Android Studio.

Command-line build is also possible if `JAVA_HOME` is configured:

```powershell
.\gradlew.bat :app:assembleDebug
```

## App Flow

1. Open the app.
2. Choose a professional reference player.
3. Tap `开始录制挥杆` to record in the app, then tap `停止并分析`; alternatively tap `上传视频分析` to select an existing video.
4. Wait for backend analysis.
5. Review score reliability, personal baseline, strongest/weakest phases, tempo, and the phase score distribution.
6. Tap a chart node or any position thumbnail to open the matching side-by-side comparison.
7. Tap `分析历史` to browse and reopen up to 20 cached analyses without uploading again.
8. Tap `双次对比`, select two sessions, and review the matched-phase curve, score changes, and paired action frames. Tapping a curve node locates the matching frame pair.
9. From a result page, tap `报告预览` to choose report sections, review the final text, copy it, or open the Android share sheet. Tap `训练计划` to turn weak phases into practical drills.

## Report Preview Center

- The report is previewed before any text leaves the app.
- Full, coach, and minimal templates provide one-tap section combinations.
- Reliability, personal baseline, tempo, and training focus can be included independently.
- The last section preference is restored the next time preview is opened; only four booleans are stored.
- Total score, ordered phase scores, and the 2D-similarity disclaimer always remain in the report.
- Unavailable sections are hidden automatically when an older history record is opened.
- The final text can be copied to the clipboard or sent through Android `ACTION_SEND` as `text/plain`.
- Videos, images, cache paths, history IDs, and backend addresses are never added to the report.

## Training Plan Optimization

- **Actionable output:** low-scoring phases are converted into drills instead of ending at a score screen.
- **Less repetition:** similar phases share a drill category, so the plan prioritizes different movement problems.
- **Measurable goals:** each exercise shows its current score and a capped next-session target.
- **Training continuity:** checklist progress is saved against the analysis record and restored when that result is reopened.
- **Focused practice:** a pauseable and resettable five-minute timer supports short practice sets.
- **Storage awareness:** the plan stores only compact completion IDs; images and analysis JSON are not duplicated.

## Swing Tempo Analysis

- Timing is derived from the same detected Address, Top, Transition, Impact, and Finish anchors used for frame selection.
- The displayed ratio compares address-to-top time with top-to-impact time; transition dwell and follow-through remain available in the API response.
- Tempo receives its own score and coaching text. It does not alter the posture/biomechanics grade.
- Tempo data is stored in each new local analysis record. Older cached analyses remain compatible and simply hide the tempo panel.
- The history chart plots posture and tempo as separate color-coded series, while dual-session comparison explains whether the newer swing is moving closer to a repeatable rhythm.

## Posture Score

- Each phase is compared with the matching professional reference instead of applying one static angle range to every frame.
- Static technique weights normalized pose shape, joint angles, and relative biomechanics at 55/30/15 percent. Detection quality is reliability, not a technique bonus.
- Adjacent-phase joint-angle changes are compared with the reference sequence, so frozen or incorrectly ordered poses lose sequence-consistency points.
- Phase targets are globally stabilized and searched inside non-overlapping time cells, preventing crossed or duplicate action nodes.
- The total uses phase importance, measurement reliability, and Huber robust weighting instead of a plain average; transition and impact matter more than early static setup frames.
- Angle wraparound, portrait/landscape aspect ratio, body scale, visible-head center, and mirrored left-handed swings are normalized before comparison.
- Non-swing videos that cannot produce a valid monotonic wrist trajectory are rejected instead of receiving a misleading score.
- The result page separates the posture score from scoring confidence. Confidence measures anchor detection, pose quality, reference coverage, and analyzed-position coverage; it is not a measure of player ability.
- The score summary reports phase consistency, the strongest phase, the weakest phase, and average pose-shape, joint-angle, biomechanics, and detection-quality components.
- Cached responses created before `scoreSummary` remain compatible and simply hide the reliability panel.

## Phase Score Distribution

- The result chart reads the same `CapturedPose` list as the position cards, so nodes cannot drift away from the displayed stages.
- Entries are sorted by `positionIndex`; the horizontal labels use the actual P01-P12 position numbers.
- The vertical axis is fixed at 0-100. It is not dynamically cropped, which prevents small score differences from looking artificially large.
- A dashed line shows the current average. The strongest stage is blue, the weakest stage is orange, and the weakest stage is selected initially.
- Tapping any chart node opens the exact matching phase detail. The full stage/score sequence is also exposed as an accessibility description.

The detailed Chinese scoring update and validation record is available at:

```text
reports/scoring_algorithm_v3_update_zh.md
reports/phase_score_chart_feature_zh.md
reports/swing_comparison_chart_feature_zh.md
reports/personal_baseline_feature_zh.md
reports/shareable_analysis_report_feature_zh.md
```

## Shareable Analysis Report

- The report is generated locally from values already visible on the result page.
- It includes optional reliability, baseline, and tempo sections when those data exist, then lists valid phases in real position order.
- Old cached analyses remain shareable; unavailable optional sections are omitted.
- Labels are normalized to one line and invalid phase scores are excluded.
- Sharing uses Android `ACTION_SEND` with `text/plain`, so no storage permission or file provider is required.
- Raw videos, images, local paths, history IDs, and backend URLs are never included.

## Personal Baseline

- The result page compares a session only with earlier sessions that use the same professional reference.
- The baseline average uses the five most recent comparable sessions; future sessions are never included when reopening an older result.
- Historical rank uses all earlier comparable records still retained by the app, up to the 20-record local history limit.
- A change above +2 points is shown as improving, below -2 as below baseline, and values in between as stable.
- Reference imports and first-time analyses hide the panel because no meaningful personal baseline exists.
- Baseline calculations remain on the device and do not trigger another upload or backend request.

## Professional Reference Images

Reference images are local files under:

```text
backend/assets/pro_refs/
```

Supported file names:

```text
sequence.jpg
sequence.jpeg
sequence.png
```

Specific per-position images can also be added and will take priority:

```text
P01.jpg
P02.png
IMPACT.jpg
TOP.png
```

Current local defaults include:

```text
backend/assets/pro_refs/rory_mcilroy/part_01.png
backend/assets/pro_refs/rory_mcilroy/part_02.png
backend/assets/pro_refs/rory_mcilroy/part_03.png
backend/assets/pro_refs/rory_mcilroy/part_04.png
backend/assets/pro_refs/tiger_woods/sequence.png
```

Import helper:

```powershell
python backend\tools\import_pro_reference.py rory C:\path\to\rory_sequence.jpg
python backend\tools\import_pro_reference.py tiger C:\path\to\tiger_sequence.png
python backend\tools\import_pro_reference.py nelly C:\path\to\nelly_sequence.jpg
python backend\tools\import_pro_reference.py annika C:\path\to\annika_sequence.jpg
python backend\tools\import_pro_reference.py stuart C:\path\to\stuart_sequence.jpg
python backend\tools\import_pro_reference.py ernie C:\path\to\ernie_sequence.jpg
```

After changing reference images, restart the backend and run a new analysis. Cached old results do not update automatically.

## Backend API

Health check:

```http
GET /health
```

Analyze video:

```http
POST /analyze?pro=Rory%20McIlroy
```

Multipart field:

```text
video
```

Import professional reference media:

```http
POST /pro-reference?pro=Rory%20McIlroy&mode=video
POST /pro-reference?pro=Rory%20McIlroy&mode=image
```

Multipart field:

```text
file
```

Image mode crops the selected sequence image into eight standard positions. Video mode parses the professional swing video with the same key-frame pipeline, stores `P01.jpg` through `P08.jpg`, and makes future analyses use that imported eight-frame reference.

Supported `pro` values currently include:

```text
Nelly Korda
Rory McIlroy
Tiger Woods
Annika Sorenstam
Stuart Appleby
Ernie Els
```

## Notes

- The Android app records or selects swing videos on the main screen; pose analysis is handled by the local backend.
- Backend reference image downloads from remote websites are disabled for speed and stability.
- Large generated folders such as `.venv`, `.gradle`, `.kotlin`, `build`, and `__pycache__` are ignored by Git.
- `local.properties` is ignored because it contains machine-specific Android SDK paths.

## Troubleshooting

If the emulator cannot reach the backend:

- Confirm the backend is running on port `8000`.
- Confirm Android uses `http://10.0.2.2:8000`.
- Restart the backend after code changes.

If the app shows old results:

- `查看上次分析` opens cached data.
- Upload and analyze a new video to regenerate results.

If Gradle fails from the terminal:

- Configure `JAVA_HOME`, or run the app from Android Studio, which usually uses its bundled JDK.
