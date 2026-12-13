# CarDrive Mate — Project Architecture, Specification & Step-by-Step Plan

> **Target Hardware:** **Honor X7** (Hand Phone / Source) + **ZmBIZI Z2** (Car Display Phone / Dash)
> **Build Strategy:** **GitHub Actions Cloud Builds** (Zero local JDK/SDK install) | Dual Flavors (`bankingSafe` for Honor X7 + `mockGpsBridge` for ZmBIZI Z2)

---

## 1. Problem Statement & Hardware Analysis

### 1.1 Real-World Constraints
1. **Car Phone (`ZmBIZI Z2`) GPS Instability:** Runs Android 11 on MediaTek Helio P60 without a dedicated SIM card. Without cellular A-GPS ephemeris and behind a windshield, its GPS suffers from slow locks and false location jumps.
2. **No Car Head-Unit / Android Auto Support:** Neither phone connects to the car infotainment system via Android Auto.
3. **Network Topology:** **Honor X7** (Snapdragon 680, Android 11+ Magic UI 4.2, A-GPS/GLONASS/BeiDou/Galileo) has the active 4G SIM and shares internet to **ZmBIZI Z2** via **Wi-Fi Hotspot** (ZmBIZI Z2 has 8 GB RAM and **128 GB storage** for offline maps).
4. **Banking Apps on BOTH Phones:** Both phones actively run banking/payment apps -> **Zero Root**.
   - **Honor X7 (`bankingSafe` flavor):** Never enables Developer Options, Mock Locations, or Accessibility.
   - **ZmBIZI Z2 (`mockGpsBridge` flavor + `bankingSafe` fallback):** Feeds fused GPS into Google Maps / Waze / 2GIS via Mock Location (verify once against installed banking apps on Z2).

---

## 2. System Architecture

### 2.1 Single Codebase — Dual Role & Dual Flavor
- **Mode A — Hand Phone (`Honor X7`, `bankingSafe` APK):** Streams Snapdragon GNSS fixes, resolves shared map URLs online, and forwards incoming **GSM + WhatsApp** caller IDs.
- **Mode B — Car Display Phone (`ZmBIZI Z2`, `mockGpsBridge` APK):** Runs Dual-GPS Fusion Engine, injects fused coordinates via feedback-guarded Mock Location provider (so Google Maps / Waze / 2GIS use Honor X7 accuracy natively), auto-launches maps, and displays top caller ID banner.

### 2.2 Dual-Transport Connectivity (Wireless — Zero Cables)
1. **Primary Link — Local Wi-Fi Hotspot WebSocket/TCP (`< 10 ms` latency):** Auto-discovers Honor X7 hotspot gateway IP via `ConnectivityManager` / `LinkProperties` (+ UDP subnet broadcast fallback).
2. **Backup Link — Bluetooth Classic RFCOMM (SPP):** Takes over automatically if Wi-Fi Hotspot is turned off.

### 2.3 Adaptive Dual-Phone GPS Fusion & Jump-Filter Engine
1. **NTP-Style Clock Sync:** Computes rolling clock offset $\Delta t$ on connect and every 60s.
2. **Stage 1 — Outlier & False-Jump Quarantine:**
   - Rejects unphysical jumps ($v > 55\text{ m/s}$ or $\sigma > 65\text{m}$).
   - If `distance(Honor, Z2) > 30m`, evaluates kinematic continuity, GNSS `usedInFix` satellites, average C/N0 SNR, and accuracy $\sigma$; quarantines the erratic stream until it matches the valid track (`< 15m`) for 3 consecutive seconds.
3. **Stage 2 — Dynamic Blending & Auto-Switching:**
   - Weighted blend $w_i = \frac{1}{\sigma_i^2} \cdot q_{\text{sat}} \cdot q_{\text{age}}$ across 4 seamless modes: `FUSED_DUAL`, `HAND_PRIMARY`, `CAR_PRIMARY`, and `DEAD_RECKONING` (5s tunnel gyro+speed hold).
4. **Feedback-Loop Guard:** Filters `isFromMockProvider` on ZmBIZI Z2 so injected coordinates never loop back into the fusion engine.

### 2.4 Navigation Handoff & Offline Map Support
- **Honor X7:** `ShareReceiverActivity` (`ACTION_SEND`) + `MapLinkResolver` (OkHttp `followRedirects = false` for `maps.app.goo.gl`) pushes `(lat, lng, label)` to ZmBIZI Z2.
- **ZmBIZI Z2:** Wakes screen and auto-launches:
  - **Google Maps (Offline Areas):** `google.navigation:q=$lat,$lng&mode=d`
  - **2GIS (Offline Vector Maps):** `dgis://2gis.ru/routeSearch/rsType/car/to/$lng,$lat`
  - **Waze (Online via Hotspot):** `https://waze.com/ul?ll=$lat,$lng&navigate=yes`

### 2.5 Cross-Device Incoming Call Display (GSM + WhatsApp)
- **Honor X7:**
  - `TelephonyCallback` / `PhoneStateListener` + `ContactsContract.PhoneLookup` for GSM SIM calls.
  - `NotificationListenerService` for incoming **WhatsApp & WhatsApp Business** voice/video calls.
- **ZmBIZI Z2:** Non-blocking top banner (`TYPE_APPLICATION_OVERLAY`, `FLAG_NOT_FOCUSABLE`) displaying Caller Name, Number, Source Badge (`GSM` / `WhatsApp`), and duration over active navigation.

---

## 3. Cloud Build Pipeline (GitHub Actions Only)

- Zero local JDK or Android SDK required on the Windows laptop.
- `.github/workflows/build-apk.yml` runs on `ubuntu-latest` with JDK 17, Android SDK (API 35), and Gradle:
  - Runs all unit tests (`testBankingSafeDebugUnitTest`)
  - Builds both `bankingSafe-debug.apk` (for Honor X7) and `mockGpsBridge-debug.apk` (for ZmBIZI Z2)
  - Uploads downloadable APK artifacts directly to each GitHub Actions workflow run.

---

## 4. Step-by-Step Build Roadmap (v1 MVP)

- **Phase 0:** Finalize plan, initialize Git, configure `.gitignore` and `.github/workflows/build-apk.yml`.
- **Phase 1:** Gradle project (`minSdk = 29`, `targetSdk = 35`), `bankingSafe` & `mockGpsBridge` flavors, Role Picker (Honor X7 vs ZmBIZI Z2), Permission & Magic UI Battery Checklist.
- **Phase 2:** Wi-Fi Hotspot WebSocket auto-discovery + Bluetooth RFCOMM SPP fallback + reconnect watchdog.
- **Phase 3:** `DualGpsFusionEngine` + unit tests (`DualGpsFusionEngineTest`) + Location/GNSS/IMU samplers + feedback-guarded `MockLocationBridge`.
- **Phase 4:** Honor X7 `ShareReceiverActivity` + `MapLinkResolver` + ZmBIZI Z2 `CarNavLauncher` (Google Maps / 2GIS / Waze).
- **Phase 5:** Honor X7 GSM + WhatsApp call monitor & contact lookup + ZmBIZI Z2 floating caller name banner.
- **Phase 6:** Stationary diagnostics screen, CI unit & APK build verification, and live Honor X7 + ZmBIZI Z2 field testing.

### Deferred to v2 (Later Expansion)
- Thermal Overheat Guard, Auto-Parking Spot Pin ("Find My Car"), Malayalam/English TTS Notification Readout, Media Remote Bridge, Overspeed Chime, Full Car Launcher UI.
