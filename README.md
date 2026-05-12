# Golf Analyzer

Golf Analyzer is an Android + local backend application for golf swing analysis.

The Android app is the frontend. It lets the user select a swing video, choose a professional reference player, send the video to a local backend, then review detected swing positions with side-by-side comparison images and advice.

The backend runs on your computer. It receives the uploaded video, detects pose frames, aligns the user's swing to the selected professional reference sequence, scores biomechanics, and returns the analysis to the Android emulator.

## Current Features

- Android frontend built with Kotlin, CameraX preview, ViewBinding, RecyclerView, and Glide.
- Local FastAPI backend for video analysis.
- Emulator-to-host backend connection through `http://10.0.2.2:8000`.
- Dynamic swing positions based on the selected professional reference sequence.
- Rory McIlroy default 12-position reference sequence from local assets.
- Local professional reference image support for:
  - Rory McIlroy
  - Tiger Woods
  - Nelly Korda
  - Annika Sorenstam
  - Stuart Appleby
  - Ernie Els
- Side-by-side detail view: user's frame on the left, pro reference on the right.
- Local last-analysis cache, so the previous result can be reopened without sending the video again.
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
3. Tap `上传视频分析`.
4. Select a swing video.
5. Wait for backend analysis.
6. Review the result grid.
7. Tap any position thumbnail to open the side-by-side comparison.
8. Tap `查看上次分析` to reopen the latest cached analysis without uploading again.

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

- The Android app no longer runs real-time TFLite analysis on the main screen. It keeps a camera preview only; video analysis is handled by the local backend.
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
