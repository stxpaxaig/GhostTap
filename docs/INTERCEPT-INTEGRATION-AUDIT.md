# iNTERCEPT Source Audit and Ghost Tap Integration Register

**Audit source:** https://github.com/smittix/intercept  
**Official project site:** https://www.intercept-sigint.com/  
**Source branch:** main  
**Audited source commit:** `d1a655e41123ee25d5b2179d7706be90cbd568b7`  
**Source version:** `2.33.89` (`config.py`)  
**License declared by source:** Apache-2.0  
**Repository snapshot:** 730 tree entries (676 blobs, 54 directory entries); recursive Git tree was not truncated.

## 1. What the source actually is

iNTERCEPT is a Linux/macOS-oriented Flask application that orchestrates external SDR binaries, networked data sources, browser maps, SSE/WebSocket streams, local databases, and optional distributed sensor agents. It is not an Android library and is not directly portable as an application dependency. Its reusable assets are primarily domain-specific parsers, signal reference data, algorithms, protocol knowledge, API clients, and provider patterns.

The official site advertises 35 modes and explicitly separates software-only services from SDR-dependent modes. The repository contains a substantial implementation beyond its landing page: Flask entry points, 45+ route modules, shared utilities, signal/device databases, agent runtime, front-end modules, and extensive tests.

## 2. Source-tree inventory

The recursive tree was inspected at the audited commit. The key source families are:

| Source family | Paths / representative files | Engineering value |
|---|---|---|
| Application and configuration | `app.py`, `intercept.py`, `config.py`, `setup.sh`, `start.sh`, `Dockerfile`, `docker-compose.yml` | Flask app lifecycle, process management, setup profiles, configuration, server security, health and deployment. Not portable wholesale to Android. |
| Signal reference data | `data/signals.json` (594 records), `data/oui_database.json`, `data/tscm_frequencies.py`, `data/wefax_stations.json`, `data/satellites.py`, `static/data/atc_frequencies.json` | Offline signal classification, OUI lookup, TSCM frequency references, WeFax station directory, satellite metadata, ATC frequency data. |
| Signal identification | `utils/signal_db.py`, `utils/signal_guess.py`, `routes/signalid.py`, `tests/test_signalid_match.py`, `tests/test_signalid_sigidwiki_api.py` | Frequency-range, bandwidth, modulation, region, and reference matching; heuristic guesses; external SigIDWiki reference lookups. |
| SDR abstraction and DSP | `utils/sdr/{base,detection,device_config,validation,rtlsdr,hackrf,limesdr,airspy,sdrplay,bladerf,usrp,hydrasdr,rtltcp_iq}.py`; `utils/ground_station/*`; `utils/waterfall_fft.py`; `utils/subghz.py`; `utils/ook.py`; `utils/morse.py` | Device discovery, SDR adapters, I/Q pipelines, FFT/waterfall, modulation/signal inspection, recording, and decoder orchestration. Requires supported physical radio or imported samples; Linux binaries are not Android-native. |
| Aircraft and aviation | `routes/adsb.py`, `routes/acars.py`, `routes/vdl2.py`, `utils/aircraft_db.py`, `utils/flight_correlator.py`, `utils/adsb_history.py` | ADS-B tracking/history, aircraft metadata, ACARS/VDL2 decoder integration. Public ADS-B data is a software-only path; raw radio reception requires SDR. No private-message decoding is part of this Ghost Tap stage. |
| Maritime and distress formats | `routes/ais.py`, `routes/dsc.py`, `utils/dsc/*`, `utils/flight_correlator.py` | AIS public vessel broadcasts and DSC parsing. Keep only public/safety metadata from authorized reception; do not ingest protected communications. |
| Satellite, weather and space | `routes/satellite.py`, `routes/weather_sat.py`, `routes/space_weather.py`, `routes/wefax.py`, `utils/satellite_predict.py`, `utils/satellite_telemetry.py`, `utils/satnogs.py`, `utils/tle_store.py`, `utils/weather_sat.py`, `utils/weather_sat_predict.py`, `utils/weather_sat_scheduler.py`, `utils/wefax.py`, `utils/wefax_scheduler.py` | TLE retrieval/storage, Skyfield pass calculations, public NOAA SWPC/NASA/HamQSL feeds, weather satellite scheduling and decoding, WeFax. Public API and orbital computation paths need no SDR; RF reception/decoding does. |
| Remote receivers | `routes/websdr.py`, `utils/kiwisdr.py`, `tests/test_websdr.py` | KiwiSDR discovery, WebSocket receiver session and audio stream. Remote observation source, not phone-local RF hardware; public receiver policies and operator access limits apply. |
| Wi-Fi and Bluetooth | `routes/wifi.py`, `routes/wifi_v2.py`, `routes/bluetooth.py`, `routes/bluetooth_v2.py`, `routes/bt_locate.py`, `utils/wifi/*`, `utils/bluetooth/*` | Passive discovery parsers, channel/RSSI analysis, tracker signatures, aggregation, device heuristics and locate trails. Android native providers are preferable for ordinary discovery. Do not import deauth, PMKID capture, credential attacks, IRK extraction, or tracking of non-consenting people. |
| TSCM and correlation | `routes/tscm/*`, `utils/tscm/*`, `utils/correlation.py`, `utils/trilateration.py`, `utils/geofence.py`, `utils/temporal_patterns.py` | Baselines, signal/device identity candidates, anomaly scoring, reports, temporal correlation, GPS trails. Correlation heuristics require recalibration and must not promote identity from MAC/name/RSSI/time coincidence alone. |
| Drone / Remote ID | `routes/drone.py`, `utils/drone/*` | ASTM Remote ID parsing/correlation and contact models. Public Remote ID broadcast interpretation is a potential software-only input where Android receives it; no interference or control operations. |
| Mesh | `routes/meshtastic.py`, `routes/meshcore.py`, `utils/meshtastic.py`, `utils/meshcore.py`, `utils/meshcore_client.py` | Device-bound LoRa mesh clients. Integrate only through existing authorized Ghost Tap USB/network adapters and declared capabilities. |
| Observations, messaging, persistence | `utils/observations.py`, `utils/event_pipeline.py`, `utils/message_normalize.py`, `utils/message_store.py`, `utils/database.py`, `utils/recording.py`, `utils/cleanup.py`, `routes/observations.py`, `routes/messages.py` | Source-tagged observations, queue/SSE fanout, normalized event storage, SQLite/PostgreSQL persistence, TTL and recording. These patterns inform Ghost Tap's existing evidence pipeline; do not port a second database. |
| Remote agents | `intercept_agent.py` (4,053 lines), `intercept_agent.cfg`, `routes/controller.py`, `utils/agent_client.py`, `docs/DISTRIBUTED_AGENTS.md` | Hub/spoke agent registration, health/capability queries, REST push/pull, per-agent API keys, remote mode start/stop, multi-agent SSE. The source history documents a prior unauthenticated controller vulnerability fixed in v2.33.6; a direct Android agent bridge must be redesigned with HTTPS, explicit peer trust, bounded schemas, allowlists, replay protection and user authorization. |
| Platform and UI | `static/js/**`, `static/css/**`, `templates/**`, `docs/**` | Browser dashboards, maps, charts, SSE/WebSocket clients, mode workspaces, documentation. Reuse interaction concepts, not the web UI stack. |
| Tests and automation | `tests/**`, `.github/workflows/**`, `scripts/**`, `plans/**` | Parser, route, decoder, lifecycle, data, and regression tests; CI, multiarch build, dataset scripts, migration plans. Tests are valuable as fixtures/specification but are Python-specific. |

## 3. Software-only functionality versus hardware-bound functionality

**Software-only candidates:** offline signal reference lookup; OUI/device reference lookup; satellite TLE parsing and pass prediction; public space-weather APIs; public aircraft/vessel API aggregation; remote KiwiSDR/WebSDR access; public SatNOGS metadata; GPS from Android location APIs; parsing user-imported IQ/audio/JSON captures; provenance-aware correlation of remote/reference/local evidence.

**Hardware-bound or external-adapter functionality:** RTL-SDR/HackRF/LimeSDR/Airspy/BladeRF/USRP/SoapySDR, rtl_fm, multimon-ng, rtl_433, dump1090, acarsdec, dumpvdl2, AIS-catcher, direwolf, SatDump, slowrx, rtlamr, monitor-mode Wi-Fi capture, Ubertooth, and GPSD USB receiver access. These are not made available by installing a Python package on Android; they require a compatible physical radio, host, driver, or remote sensor agent.

**Remote is not local:** KiwiSDR, remote agents, public APIs and public tracking feeds must carry a remote-provider identity, source timestamp, retrieval timestamp, provider URL, freshness and confidence. Their evidence must not be described as phone-local RF reception.

## 4. Security and scope findings

- The project explicitly targets authorized use and has a substantial RF/security toolchain. The README lists aircrack-ng, HackRF, hcxtools and Ubertooth in its RF Security profile; setup scripts install monitor-mode and PMKID tooling.
- The source includes Wi-Fi monitor-mode scanning, PMKID capture dependencies, deauthentication detection, tracker/IRK helpers, and location trails. These are not being imported as arbitrary attack or covert-tracking functions.
- Ghost Tap integration is restricted to passive public broadcasts, public datasets/APIs, user-owned or explicitly authorized equipment, user-imported recordings, and explicitly trusted remote agents. No deauthentication, credential capture, protected-communications decoding/decryption, authentication bypass, jamming, spoofing, or non-consensual person tracking.
- The agent design must not be copied as-is. The security documentation records a prior controller flaw where unauthenticated routes exposed agent API keys and allowed remote hardware actions; later releases added controller auth. The Android integration will use a new typed, allowlisted provider contract rather than exposing the raw remote agent command API.
- No iNTERCEPT Python runtime, Flask server, privileged Docker container, shell-based SDR toolchain, or duplicate SQLite/Postgres store is added to Ghost Tap.

## 5. License and attribution

The repository root `LICENSE` is Apache License 2.0 and identifies Copyright 2025 smittix. Ghost Tap carries the Apache license text and a NOTICE file with source repository, source file, source commit, filtering/modification description, and retained per-record SigIDWiki links for the bundled signal-reference derivative.

The Python and native dependencies are separate projects with their own licenses; the source's `requirements.txt` and `pyproject.toml` do not constitute a complete license inventory or a lockfile. No third-party runtime dependency is bundled by this first integration. Before any library/binary is redistributed, its own license and notice must be audited.

## 6. First implemented integration stage

### Offline public-scope signal reference lookup

- Source: `data/signals.json` at `d1a655e41123ee25d5b2179d7706be90cbd568b7`.
- Source catalog size: 594 entries.
- Bundled subset: 180 entries, filtered to public/consumer/amateur/weather/aviation/maritime/satellite/ISM reference domains and excluding military, cellular, trunked-radio, number-station, utility, interference, scrambling, encryption, keyfob, SCADA and meter categories/names.
- Ghost Tap path: `InterceptSignalReferenceIndex` → `WorldEncounterRegistry.observe` → existing `OperationRegistry` → existing `CapabilityRegistry` → VNIC planner/loop.
- Evidence grade: REFERENCE, channel REPOSITORY, source ID `intercept.signal-reference`. It never confirms identity or claims a live signal was received.
- User invocation is a normal registered READ operation with typed inputs `frequency_hz`, `frequency_mhz`, `modulation`, and `query`.
- Unit tests cover range/modulation matching, text search, no-match behavior, empty input, parser validation, and the invariant that reference matches remain UNKNOWN / unconfirmed.

This stage is a real offline provider integration, not a dashboard stub. It does not yet integrate live public APIs, remote receivers, imported IQ decoding, or physical SDR hardware.

## 7. Next integration stages (not yet complete)

1. Public space-weather provider (NOAA SWPC / NASA SDO / HamQSL) with timestamps, caching, and stale/error states, mapped into reference observations.
2. TLE/Celestrak/SatNOGS metadata and orbital pass predictions using phone GPS; no SDR required.
3. Public ADS-B/AIS API providers, explicitly remote/reference observations and not private aircraft/ship communications.
4. User-imported audio/IQ/JSON recordings and offline DSP/decoder fixtures, with no live interception of protected communications.
5. Trusted remote sensor providers with HTTPS, explicit peer enrollment, signed identity, bounded typed schemas, provenance and health lifecycle.
6. Physical SDR and other radio adapters only through actual attached hardware or a trusted remote provider; never claim software emulates a missing radio.
7. Full cross-domain extraction and test inventory for every remaining route, utility, dataset, tool, dependency, and workflow in the upstream tree.

## 8. Verification ledger

The source audit is pinned to the upstream commit above. The first Android implementation is being validated by Ghost Tap CI; the test/build result must be appended after the matching commit's workflow completes. CI does not prove on-device RF behavior or live external API availability.



## 9. NOAA SWPC public space-weather provider — implemented in the next stage

- Upstream source: `routes/space_weather.py` and `tests/test_space_weather_solar_wind.py` at the pinned iNTERCEPT commit. The upstream implementation uses NOAA SWPC static JSON products, including Kp index, NOAA scales, alerts, real-time solar-wind plasma and magnetic field, GOES X-ray products, solar probabilities/regions, and HamQSL band conditions; it also references NASA SDO imagery and NOAA D-RAP/OVATION image products.
- Ghost Tap implementation uses five fixed HTTPS endpoints from `https://services.swpc.noaa.gov`: Kp, scales, alerts, real-time wind plasma and magnetic field. It uses 8-second timeouts, a 1.5 MB response cap, parallel bounded requests, partial-result parsing, and a five-minute in-memory cache. No user-controlled URL is accepted.
- Results retain NOAA source URLs, source timestamps, retrieval time, alert count and stale status, then enter `WorldEncounterRegistry` as HTTP_API / REFERENCE evidence under one stable remote source identity. No local RF reception is claimed.
- A canonical READ operation exposes the briefing through the existing OperationRegistry/CapabilityRegistry/VNIC route. Tests cover current Kp parsing, NOAA scale fields, solar-wind values, alerts, partial feeds, malformed/unavailable feeds, and remote-reference provenance.
- Additional NOAA/NASA image products, HamQSL band conditions, CelesTrak/SatNOGS, public aircraft/vessel feeds and KiwiSDR are separate stages and are not implied to be included by this provider.



## 10. Official-site cross-check and documentation discrepancies

The official landing page `https://www.intercept-sigint.com/` advertises 35 modes and 200+ protocols. Its capability descriptions cover pager/POCSAG/FLEX, rtl_433 sensors, HackRF Sub-GHz, listening-post audio, CW/Morse, offline Signal ID, KiwiSDR/WebSDR, Spy Stations, APRS, utility meters, ADS-B, ACARS, VDL2, AIS, satellite tracking, NOAA APT/Meteor LRPT, ISS/HF SSTV, WeFax, GPS, radiosonde, space weather, Wi-Fi, Bluetooth/tracker detection, BT/Wi-Fi locate, TSCM, drone Remote ID, Meshtastic, remote agents, offline mode and system health. The source-tree inventory annex records all 676 file paths and sizes; source-code audit coverage is recorded by module family above.

**Important stale security discrepancy:** the official landing page's quick-start text still states `admin/admin` as default credentials. The current repository's `docs/SECURITY.md` explicitly states there is no default password: first-run startup generates a random admin password and requires it to be changed. The repository security guidance is the authoritative current behavior; Ghost Tap does not copy or recommend the landing-page default credentials.

The landing page also lists a $25 minimum RTL-SDR hardware requirement and calls out optional monitor-mode Wi-Fi adapters and GPS receivers. This supports the software/hardware split: satellite calculations and space-weather/public-data services can run without SDR; RF capture, demodulation and decoder modes require compatible physical hardware or a separately identified remote receiver.

## 11. Source path and test coverage counts

The pinned upstream recursive tree inventory is stored in `docs/INTERCEPT-SOURCE-TREE-INVENTORY.md`: 676 file blobs and 54 directories (730 entries total, not truncated). The repository contains 59 route Python files, 140 utility Python files, 137 test files, 8 data files, and one build script under `scripts/`. This provides a complete path-level index; it does not imply that every static image, font, minified browser asset, binary or every line of every test has been semantically reviewed. Code audit proceeds by subsystem, with source/test paths and remaining gaps tracked here.

## 12. Extracted external tool and dependency inventory

The upstream `utils/dependencies.py` defines the following host tools and profiles: pager (`rtl_fm`, `multimon-ng`, `rtl_test`); 433-MHz sensor (`rtl_433`); Wi-Fi (`airmon-ng`, `airodump-ng`, `aireplay-ng`, `aircrack-ng`, `hcxdumptool`, `hcxpcapngtool`); Bluetooth (`hcitool`, `bluetoothctl`, `hciconfig`); aircraft (`dump1090`, `rtl_adsb`, `readsb`); ACARS (`acarsdec`); AIS (`AIS-catcher`); APRS (`direwolf`); orbital calculations (`skyfield`); SDR abstraction (`SoapySDRUtil`, `rx_fm`, `LimeUtil`, `SoapyLMS7`, `hackrf_info`, `SoapyHackRF`); Sub-GHz (`hackrf_transfer`, `hackrf_sweep`, `rtl_433`); radiosonde (`auto_rx.py`); and TSCM (`rtl_power`, `rtl_fm`, `rtl_433`, Wi-Fi and Bluetooth scanners). The upstream setup/build scripts also integrate SatDump, slowrx, acarsdec, dumpvdl2, rtl_tcp, rtlamr, and other external decoders.

Python dependencies from `requirements.txt`/`pyproject.toml` include Flask, Flask-WTF, Flask-Compress, Flask-Limiter, requests, Werkzeug, Bleak, Skyfield, NumPy, SciPy, Pillow, PySerial, Meshtastic, MeshCore, Scapy, qrcode, cryptography, Flask-Sock, simple-websocket, websocket-client, psutil, Paho MQTT, psycopg2-binary, Gunicorn and Gevent. No Python/host runtime or native SDR binary is bundled in Ghost Tap by this integration. Each external package/tool requires a separate license and Android/ABI/driver audit before redistribution.

**Excluded from automatic Ghost Tap operation:** `aireplay-ng` deauthentication/packet injection; PMKID capture/extraction tools; password/handshake attacks; protected communications decoding/decryption; IRK extraction for non-consenting tracker/person location; covert surveillance or interference. Passive, authorized, public-data and user-owned-lab subsets remain eligible.


## 13. Executable core signal-analysis path

The app no longer registers the offline iNTERCEPT catalog as its signal capability. The canonical operation is `intel.intercept.analyze-signal-capture`, registered by `registerInterceptSignalOperations()` during app startup and published through the existing OperationRegistry-to-CapabilityRegistry bridge.

`SignalIntelligenceEngine` is an executable core subsystem. It:
- imports Flipper Sub-GHz RAW and IR capture formats;
- invokes Ghost Tap's existing Princeton Sub-GHz decoder and built-in NEC/Samsung/Sony IR parser registry;
- calculates pulse count, duration, mark/space timing statistics and stable SHA-256 fingerprints;
- retains decoded fields, parser identity, confidence, source, acquisition mode and warnings;
- publishes the result as an encounter in the existing WorldEncounterRegistry, which is the evidence surface consumed by VNIC;
- creates an unconfirmed protocol candidate when a decoder validates a frame;
- retains unknown captures and their measured features when no parser validates them;
- exposes live adapter entry points that publish OBSERVED evidence, while file imports are marked HYPOTHESIS.

This is functional protocol analysis, not a catalog-only lookup. It does not claim that a file import is a current RF observation or that a decoded protocol proves transmitter identity. The live adapter entry points are ready for supported receiver transports to call; they do not manufacture an RF front end.

## 14. Removed unlicensed derived catalog from APK assets

The bundled `signals-public.json` derived from the upstream Artemis-DB/GPL data is removed from Android assets together with its iNTERCEPT catalog metadata/license/notice files. The corresponding offline catalog parser and test are removed. The Android package no longer redistributes those catalog records. The app's Apache-licensed source integration remains independent of that derived dataset.


## 10. Unified core intake implementation status — 2026-12-10

The first cross-provider evidence-ingestion stage is now in Ghost Tap mainline:

- `WorldEvidenceIngestion.kt` is a shared validation/provenance boundary that forwards into the existing `WorldEncounterRegistry`; it is not a second evidence registry or memory store.
- Provenance distinguishes source family, acquisition mode, HTTPS source URI, pinned source revision, source observation time and local retrieval time.
- The signal capture analyzer and NOAA SWPC provider now use this same intake.
- Evidence grades are preserved. Imported capture = HYPOTHESIS; public API/remote reference = REFERENCE; simulator = SIMULATED; physical observation = OBSERVED; live session = CONNECTED; independently verified outcome = VERIFIED. No automatic grade promotion is permitted.
- Tests enforce source/retrieval time separation, provenance retention, reference non-promotion, HTTPS URL policy and VERIFIED-only identity proof.

This is a connected first stage, not completion of the extraction. Remaining iNTERCEPT source families must be implemented incrementally as real providers/adapters through the same world model and canonical operation system. Priority software-only candidates are satellite/TLE metadata and pass prediction, public ADS-B/AIS data, KiwiSDR/WebSDR remote receiver discovery/session, and other public space/weather sources. Hardware-bound SDR/DSP/decoder tools require a real compatible adapter, supported external host or trusted remote sensor. No Android software-only claim may imply missing physical RF hardware.

The source repository's current audited pin remains `d1a655e41123ee25d5b2179d7706be90cbd568b7`. Recheck upstream before further work and continue the exhaustive per-component license/dependency/test audit. The complete inventory does not mean every binary/static asset was semantically inspected.


## 11. Executable software-only provider stages — 2026-12-10

The following iNTERCEPT-derived software-only paths are now connected to Ghost Tap's canonical operation and evidence architecture:

| Capability | iNTERCEPT source | Ghost Tap implementation | Evidence / current boundary |
|---|---|---|---|
| NOAA space weather | `routes/space_weather.py` | `InterceptSpaceWeatherProvider`; `intel.intercept.space-weather-briefing` | Remote public API / REFERENCE; no local RF claim. |
| Flipper IR/Sub-GHz signal analysis | `routes/subghz.py`, `routes/signalid.py`, upstream decoder/reference patterns | `SignalIntelligenceEngine`; `intel.intercept.analyze-signal-capture` | Imported file = HYPOTHESIS; live adapter entry point = OBSERVED only when supplied a real capture. |
| KiwiSDR receiver directory | `routes/websdr.py`, `utils/kiwisdr.py` | `InterceptKiwiSdrProvider`; `intel.intercept.find-remote-kiwisdr` | Remote directory = REFERENCE. Receiver session/audio streaming is not yet integrated. |
| CelesTrak TLE acquisition | `routes/satellite.py`, `utils/tle_store.py` | `InterceptTleProvider`; `intel.intercept.refresh-satellite-elements` | Remote orbital catalog = REFERENCE. TLE parser is implemented; SGP4 pass prediction/ground tracks are not yet implemented. |

All four paths now use `WorldEvidenceIngestion` → existing `WorldEncounterRegistry` → existing VNIC/persistence. The intake preserves source identity, acquisition, provider URL, source revision/time and retrieval time, without upgrading evidence grades.

The upstream `utils/satellite_predict.py` uses Skyfield `EarthSatellite.find_events()` to calculate AOS/TCA/LOS, trajectories and ground tracks. Ghost Tap has not yet ported a validated SGP4 implementation; the new TLE provider deliberately does not substitute a rough two-body estimate and mislabel it as an accurate pass prediction.

The upstream KiwiSDR client uses a WebSocket session with audio frame parsing, keepalive and tune controls. Ghost Tap currently imports the public directory and metadata only; it does not yet implement the remote WebSocket audio session. The receiver endpoint is metadata, not proof of a working connection.

Remaining source families stay open: public ADS-B/AIS feeds (verify upstream availability and public API terms before adding), secure remote sensor agents, imported audio/IQ DSP, TSCM baseline/correlation algorithms, APRS/Morse/WeFax/weather satellite decoder paths, drone Remote ID parsing, MeshCore/Meshtastic adapter alignment, and physical SDR adapters. Preserve hardware/remote/software distinctions and per-component license review.


## 12. Native/VNIC evidence convergence and planner wiring — 2026-12-10

The shared `WorldEvidenceIngestion` boundary now covers the major existing local and cognitive sources as well as the iNTERCEPT-derived providers:

- Android Wi-Fi scan broadcasts → `android-native.wifi`.
- Android host reachability probes → `android-native.network`.
- Android mDNS/NSD service resolution → `android-native.nsd`.
- BLE, USB, NFC, network, visual, manual and VirtualESP32 investigation reports → `ghosttap.investigation.*`.
- VNIC repository/documentation research → `vnic.research.repository` / `vnic.research.documentation`.
- VNIC execution outcomes → `vnic.execution`.
- ESP32-C6 simulation telemetry → `esp32sim.embedded`.
- Signal capture, NOAA SWPC, remote KiwiSDR directory and CelesTrak TLE → their dedicated provider source families.

These records all enter the same WorldEncounterRegistry and existing memory attachment. No second planner, registry, executor or memory store was introduced.

Planner rules now route natural-language requests for remote KiwiSDR/WebSDR receivers, satellite/TLE/CelesTrak orbital catalog data and space-weather intelligence to the corresponding registered READ operations. Tests cover KiwiSDR frequency conversion, satellite group selection and NOAA space-weather intent routing.

The intake validates bounded target IDs, metadata size, candidate fields and machine-safe provenance; provider source revisions are pinned to the audited iNTERCEPT commit where the implementation was ported from it.

The original master directive is preserved verbatim in `docs/GHOSTTAP-INTERCEPT-MASTER-DIRECTIVE.md`; continue treating the extraction inventory as an open implementation ledger, not a completed checklist.


## 13. Public ADS-B aircraft intelligence provider — 2026-12-10

- Upstream capability family: iNTERCEPT `routes/adsb.py`, aircraft database and event/position pipeline. The original route is primarily a local SDR/dump1090 orchestration service; Ghost Tap does not port the Linux process manager or imply that the phone can receive ADS-B RF.
- Software-only provider: `https://api.adsb.lol/v2/point/{lat}/{lon}/{radiusNm}`. The API supports unauthenticated public position snapshots, a maximum 250 nautical-mile radius, and returns the readsb-style aircraft array plus feed/server timestamps. Requests are bounded by HTTPS host allowlist, 10-second connect/read timeouts, a 2 MB response cap, radius validation and a short observer-specific cache.
- Ghost Tap implementation: `InterceptAdsbProvider`; canonical operation `intel.intercept.find-public-aircraft`; planner routes nearby-aircraft intent to the operation and uses the phone's last-known location when coordinates are omitted. The operation returns an actionable permission/location error if no usable fix exists.
- Every aircraft record enters `WorldEvidenceIngestion` → `WorldEncounterRegistry` as HTTP_API / REFERENCE evidence under `public:aircraft:address:{hex}`. readsb Unix-second `now` is converted to milliseconds; `seen_pos` determines position-observation time, while `seen` remains separate last-message age. ADS-B, MLAT and TIS-B source types and field lists are preserved. Transponder address/callsign/registration remain unconfirmed candidates; no local RF reception or verified physical identity is claimed.
- Dataset/API license: adsb.lol publishes the feed under ODbL 1.0; Ghost Tap includes provider attribution and records `license=ODbL-1.0` in each observation. ODbL share-alike obligations apply to derivative databases; this integration does not bundle a static aircraft database.
- Tests: parser and malformed-record handling, endpoint allowlist, source/retrieval timestamp separation, ODbL metadata, reference-grade non-promotion, and natural-language planner selection.
- Remaining limitation: this stage is a bounded live public-feed lookup, not an aircraft history store, RF decoder, alert service, or complete ADS-B Exchange/iNTERCEPT route port. Feed availability, rate limits and geographic coverage are external.



## 19. Complete iNTERCEPT file census and tool inventory

- `docs/INTERCEPT-SOURCE-MANIFEST.md` records all 676 blobs from the pinned recursive Git tree, including 59 route modules, 140 utility modules, 137 test files and every other tracked UI/data/configuration/docs/deployment file. The tree was not truncated.
- The source project website advertises 35 modes and 200+ protocols; this is broader than the subset currently ported.
- Python dependencies: Flask, Flask-WTF, Flask-Compress, Flask-Limiter, Requests, Werkzeug, Flask-Sock, simple-websocket, websocket-client, Skyfield, PySerial and Bleak. Optional packages include psycopg2-binary, SciPy, NumPy, Pillow, Meshtastic, MeshCore, Scapy, qrcode[pil], cryptography, psutil, Paho-MQTT, Gunicorn and gevent. Development dependencies include pytest, coverage/mocking/timeouts, Ruff, Black, mypy, types-flask and pre-commit.
- OS tools found across `utils/dependencies.py`, `docs/HARDWARE.md`, `setup.sh` and route modules: rtl_fm, rtl_test, rtl_power, rtl_433, rtl_adsb, rtl_tcp, multimon-ng, dump1090/readsb, acarsdec, dumpvdl2, AIS-catcher, direwolf, rtlamr, auto_rx.py, SatDump, slowrx, ffmpeg, Icecast, airmon-ng, airodump-ng, aireplay-ng, aircrack-ng, hcxdumptool, hcxpcapngtool, hcitool, bluetoothctl, hciconfig, SoapySDRUtil, rx_fm, LimeUtil, SoapyLMS7, hackrf_info, SoapyHackRF, hackrf_transfer, hackrf_sweep, GPSD, Docker and MQTT.
- Linux host binaries are not Android APIs. Hardware-bound tools require compatible SDR/radio/USB hardware, a separate host process or an explicitly trusted remote sensor. No arbitrary shell execution or silent hardware emulation is introduced.
- The 594-record signal dataset, OUI database, TSCM frequency tables, WeFax stations, satellite/ATC datasets and other data/media assets have individual licensing/provenance questions. They are not automatically cleared by the source-code Apache license and are not bundled unless individually cleared.

## 20. Signal-frequency heuristic and SigID Wiki reference integration

- `InterceptSignalGuessEngine` ports all 20 `SignalTypeDefinition` entries and scoring logic from pinned `utils/signal_guess.py`. It uses frequency ranges, region, modulation, bandwidth and burst/repetition observations. It returns a primary candidate, alternatives, LOW/MEDIUM/HIGH confidence and an explicit hypothesis explanation.
- Every local heuristic result is published as `WorldChannel.USER_SUPPLIED` / `WorldEvidenceGrade.HYPOTHESIS` through `WorldEvidenceIngestion`; confidence is capped below identity verification. An unmatched frequency is described as absent from the current heuristic table, not as unused.
- `InterceptSigIdWikiProvider` ports the upstream `routes/signalid.py` Semantic MediaWiki workflow: exact frequency variants, search fallback, bounded response size/timeouts, fixed HTTPS API host, cached results, frequency-distance/mode/modulation ranking and validated SigID Wiki page URLs. It stores only title/frequency/mode/modulation metadata and links; it does not copy wiki page text or bundle the 594-record dataset.
- New operation `intel.intercept.identify-signal` combines local heuristic hypotheses with optional public SigID Wiki reference evidence. The existing Planner routes measured-frequency natural-language requests to it.
- Tests cover representative frequency definitions, regional allocation differences, modulation/bandwidth/burst ranking, unknown-frequency caveats, Semantic MediaWiki parsing/ranking, page URL validation, and REFERENCE/HYPOTHESIS evidence separation.
- Selected code is attributed to iNTERCEPT at pinned revision `d1a655e41123ee25d5b2179d7706be90cbd568b7`; full Apache-2.0 text and porting notice are retained under `licenses/`. External SigID Wiki page content is not redistributed.

## 21. Current validated build and next validation boundary

- Build #1015 / run ID `48548118524`, source SHA `aeaa7bd679ed6f7783c96376ce6fce86b8a0878b`: **JVM unit tests passed and APK packaging passed**.
- ESP32sim checkout, Rust target setup, embedded C6 native runtime build/stage, debug APK build, and embedded C6 class/native-link verification all completed successfully.
- Artifact: `ghosttap-debug`, ID `16407972098`, 43,317,794 bytes, SHA-256 `d1df82d23256d3cf105f83771e46ae1ed0a0c7afcfd6b190eead575dfaa81fe4`, expires 2027-03-10. Run: https://github.com/stxpaxaig/GhostTap/actions/runs/48548118524.
- This artifact contains the ESP32sim C6 runtime/firmware staged by the workflow, plus ADS-B source/timestamp semantics, SGP4 pass engine, Remote ID BLE path and provenance-aware native scan intake. It does not include the new signal heuristic/SigID Wiki files until their own mainline CI run passes.
- This artifact proves packaged simulator classes/native linkage, not physical ESP32-C6 radio behavior.

## 22. Open iNTERCEPT work remains

- KiwiSDR: public directory discovery plus live WebSocket session, AM/USB/LSB/CW tuning, SND frame parsing, 44.1 kHz PCM16 Android playback, S-meter reporting and keepalive are implemented. Foreground-service persistence and automatic reconnect remain open.
- ADS-B: remote feed provider only; no local RTL-SDR decoder, track history or alerting workspace.
- Remote ID: BLE Basic ID/Location only; Wi-Fi beacon monitor-mode ingestion, multi-message aggregation and RF detector correlation remain.
- Signal identification: local 20-entry heuristic and SigID Wiki metadata lookup; no bundled 594-entry signal database or broad demodulator/decoder suite.
- AIS, ACARS, VDL2, APRS, DSC, pager, RTL-AMR, radiosonde, weather-satellite, SatDump, SSTV, WeFax, Meshtastic/MeshCore and Bluetooth tracker-signature algorithms remain unported or require separate host/hardware integration.
- Distributed agents require a new authenticated, typed, replay-resistant trust protocol; do not port the upstream arbitrary-command agent as-is.
- The source manifest is an exhaustive path census, not a claim of exhaustive semantic porting. Every route/utility/data asset still needs an explicit status, license decision, compatibility decision, operation/UI wiring and tests.


## 23. Live KiwiSDR remote receiver session

- `KiwiSdrProtocol` ports the upstream `utils/kiwisdr.py` WebSocket handshake and command sequence, including auth, compression, AGC, AM/USB/LSB/CW filter settings, audio-rate negotiation and keepalive.
- `KiwiSdrSessionManager` connects only to a receiver returned by the public KiwiSDR directory provider. It validates public network addressing, pins the resolved DNS addresses for the WebSocket request, rejects private/local/reserved destinations, limits incoming SND frame size, and does not accept arbitrary user-supplied host URLs.
- The SND parser validates the 10-byte header, sequence number and signed S-meter value, then routes PCM16 mono 44.1 kHz audio to Android `AudioTrack`. The remote receiver is explicitly identified as remote; this is not phone-local RF reception.
- New operations connect, tune, disconnect and report status. The connect operation records a CONNECTED-grade remote-session event in the existing shared world evidence store. Planner natural-language routing supports connect/listen, tune, disconnect and status intents.
- Tests cover handshake commands, mode filters, frequency bounds, WebSocket URL construction, SND parsing and malformed frame rejection. JVM CI passed in build #1018 before this feature was added; this Kiwi implementation needs its own CI run.
- Foreground media-playback service/notification, shared ConnectionEngine lifecycle and bounded three-attempt automatic reconnect (1s/2s/4s backoff) are implemented. Remaining: receiver selection based on Android last-known location and live-device testing against a real public KiwiSDR.


## 24. SatNOGS satellite-transmitter catalogue — software-only integration

- Upstream source: `utils/satnogs.py`, which retrieves transmitter records from the public SatNOGS DB API and groups them by NORAD ID. Ghost Tap uses the API's per-satellite filter instead of downloading the entire catalogue.
- New `InterceptSatnogsProvider` converts downlink/uplink/center frequencies from Hz to MHz, preserves mode, baud, service, status, type, inverted and unconfirmed fields, filters mismatched NORAD rows, bounds the response to 2 MB, uses fixed HTTPS host/timeout and caches each NORAD ID for 24 hours.
- New READ operation `intel.intercept.lookup-satellite-transmitters` exposes the lookup, and Planner routes ISS frequency requests (NORAD 25544) plus explicit NORAD-frequency requests to it. A satellite-frequency request without an ID is left as a non-auto step requesting the missing input. It publishes `REFERENCE` evidence to the existing `public:satellite:norad:<id>` / `INFRASTRUCTURE` encounter used by the CelesTrak TLE provider; it does not create a second satellite registry or claim a live RF observation.
- Data attribution and license metadata are retained in each evidence record. SatNOGS DB states that its API data are distributed under CC BY-SA 4.0 and that the database is community-contributed; the attribution notice is `licenses/SATNOGS-DB-ATTRIBUTION.md`. <Link url="https://docs.satnogs.org/projects/satnogs-db/en/stable/api.html" title="SatNOGS API and license"/> · <Link url="https://db.satnogs.org/about/" title="SatNOGS DB About and data provenance"/>.
- Tests cover Hz-to-MHz conversion, NORAD filtering, active/inactive status, empty catalogs, attribution metadata and shared-encounter REFERENCE grading. Planner tests cover ISS/NORAD frequency routing and missing-ID handling.
- No receiver hardware is needed to query the catalog. This does not implement live satellite reception or transmission.


## 25. KiwiSDR bounded session recovery

- An unexpected WebSocket close/failure after a verified connection now transitions the shared ConnectionEngine session to `RECONNECTING`, removes the dead native handle, releases audio, and schedules three bounded retries with 1s/2s/4s backoff. Each retry re-resolves and validates the public receiver host, rebuilds the WebSocket, replays the handshake/tuning sequence, and only restores `CONNECTED` after the new socket/audio stream is verified.
- User-initiated disconnect and explicit server-full/rejection responses suppress automatic retry. Exhausted retries leave an ERROR session with no live handle; process death still restores metadata as `RESTORE_REQUIRED`, never as a live socket.
- The foreground notification remains ongoing while reconnecting and displays retry progress. Tests cover bounded backoff and the shared ConnectionEngine's handle removal/reacquisition lifecycle. CI and physical-device validation are pending.


## 26. Conservative cross-encounter evidence correlation — 2026-12-10

- Upstream source family reviewed: iNTERCEPT `utils/tscm/correlation.py`, `utils/tscm/baseline.py` and `utils/tscm/advanced.py` at the pinned source revision. The upstream TSCM package contains device-risk scoring, tracker signatures, persistent device identifiers, environmental baseline storage and Wi-Fi/Bluetooth/RF cross-protocol heuristics. Those features are not copied wholesale: identity tracking, tracker-location trails and unsupported threat claims are excluded from this first Android stage.
- Ghost Tap now has `InterceptEvidenceCorrelationEngine`, which reads the existing `WorldEncounter` evidence records and emits bounded relationship leads for: exact fingerprints reported by independent source IDs; coincident center-frequency values observed across different channels inside a time window; and shared protocol labels across different channels.
- The engine only examines recent evidence (default 120 seconds; configurable from 1 second to 1 hour), caps output at 100 links, and returns the two encounter IDs plus the supporting evidence IDs. It does not merge encounters, change evidence grades, infer a device identity, or persist a parallel graph.
- Confidence is deliberately conservative: exact shared fingerprints receive 0.72 only when both evidence records are physical-world grades, otherwise 0.42; coincident frequency is 0.38; shared protocol context is 0.25. Explanations explicitly state that these are contextual leads, not identity proof.
- READ operation `intel.intercept.correlate-world-evidence` is registered through the existing `OperationRegistry`; Planner natural-language routing exposes it to VNIC. It reads `WorldEncounterRegistry.all()` and uses the existing shared evidence model.
- Six focused tests cover independent fingerprint sources, same-source exclusion, reference-grade confidence, cross-channel frequency coincidence, stale-evidence exclusion and protocol-context-only results. A Planner integration test covers “cross-correlate … last 5 minutes” routing.
- Validation boundary: the code and tests are committed to `main`; the latest commit's CI result must pass before this stage is considered build-verified.
- Still open: this is not the full upstream TSCM subsystem. Persistent baseline recording/diff, baseline health, per-device timelines, signal anomaly scoring, and broader Wi-Fi/Bluetooth/RF correlation require separate Android-native implementation and dedicated tests. No MAC/BSSID tracker or non-consensual person-location logic is added.


## 27. Anonymous environmental baseline capture and comparison — 2026-12-10

- Upstream source: `utils/tscm/baseline.py` at pinned revision `d1a655e41123ee25d5b2179d7706be90cbd568b7`. The original recorder stores BSSIDs, client MACs, Bluetooth addresses and RF frequencies. Ghost Tap does not port the per-device address tables or tracking behavior.
- `InterceptTscmBaselineEngine` instead aggregates fresh physical evidence into anonymous signatures based on observation channel, normalized protocol label and 100 kHz frequency bucket. It records only aggregate counts and optional mean RSSI; raw evidence fingerprints, MAC/BSSID values and location trails are excluded.
- Baselines are retained as EPISODIC records in the existing VNIC `VnicMemoryStore` / `vnic.db`. The world registry exposes narrow remember/recall forwarding to that already-attached store; no parallel persistence system is added.
- Comparison reports new signatures, signatures absent on channels that were actually observed, signatures that remain unassessed because their channels were not observed, and sufficiently sampled RSSI changes (at least two samples on both sides and a 12 dB threshold). It does not calculate a surveillance/threat score.
- Capture and compare are registered READ operations and Planner intents. Their derived results enter the shared world model as HYPOTHESIS evidence, not verified facts.
- Hardware/provider coverage remains a hard boundary: the baseline can only summarize fresh observations already produced by enabled, permissioned providers. It cannot detect signals or devices outside their coverage.
- JVM tests cover data filtering, identifier exclusion, persistence reuse, coverage-aware diff semantics, RSSI thresholds and Planner routing. CI validation is pending for the commit that adds this stage.


### Baseline integration hardening follow-up

- CI exposed and corrected the Kotlin visibility error in the comparison summary formatter.
- Baseline evidence is now restricted to local radio/proximity channels (Wi-Fi, BLE, Bluetooth Classic, NFC, RFID, IR, Sub-GHz, 802.15.4 and cellular-capable adapters); remote HTTP/API session records and non-radio evidence cannot contaminate a local environmental baseline.
- Android Wi-Fi scan evidence now carries its observed center frequency and RSSI in explicit normalized metadata fields. The baseline parser accepts the native frequency key and aggregates signal levels.
- If VNIC has fallen back to volatile in-memory storage because Room could not open, baseline capture refuses to claim persistence. It requires the existing Room-backed VNIC store.
- Added regression coverage for the above boundaries. Validation remains pending until both CI jobs pass on the exact mainline head.


### Build #1044 validation result — 2026-12-10

- Exact validated main head: `4d6a14172359fb92a3cd9ee827d2d75b02076b7c`; workflow run [#1044](https://github.com/stxpaxaig/GhostTap/actions/runs/48629128310) passed both Android APK packaging and JVM tests.
- Downloaded JVM reports: 1,935 tests, 0 failures, 3 ignored. Focused counts: evidence correlation 6 passed; TSCM baseline 7 passed; Planner integration 15 passed; no failures in those reports.
- Downloaded APK artifact `ghosttap-debug` (artifact ID `16448940547`): 62,590,462 bytes; SHA-256 `0d160b71f7f78f423ab84814c85cf1c281726eaf8bb50fa70a3d4d91af9b7ba7`.
- The baseline hardening is now build/test/package validated. This remains software/CI validation, not a claim that the phone has performed a live environmental survey or that all local radio bands/providers are available.


## 2026-12-19 current-main reconciliation

Earlier sections that describe KiwiSDR live sessions, SGP4/SDP4 pass prediction, FlipperZeroEmu Termux operations, or shared ConnectionEngine recovery as absent are historical snapshots and are superseded by current main. The current source contains the live remote KiwiSDR WebSocket/audio session and reconnect path, SGP4/SDP4 prediction, and the FlipperZeroEmu Termux/PRoot bootstrap plus typed operations. The current main capability audit and unified source ledger hold the current dispositions. This does not mean every upstream iNTERCEPT route, utility, dataset, asset or test has been ported; the exhaustive licensing/implementation crosswalk remains incomplete. KiwiSDR is a remote receiver session, not phone-local RF capture; FlipperZeroEmu results remain simulated.
