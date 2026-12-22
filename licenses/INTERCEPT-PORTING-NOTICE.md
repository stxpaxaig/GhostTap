# iNTERCEPT source attribution and porting notice

Source project:
- Official site: https://www.intercept-sigint.com/
- Repository: https://github.com/smittix/intercept
- Pinned source revision: d1a655e41123ee25d5b2179d7706be90cbd568b7
- Declared upstream license: Apache License 2.0. Full text: INTERCEPT-APACHE-2.0.txt.

Selected code-derived components ported into Ghost Tap:
- Signal frequency/modulation heuristic definitions and scoring from utils/signal_guess.py.
- SigID Wiki Semantic MediaWiki lookup/ranking from routes/signalid.py.
- KiwiSDR public directory parser/provider from routes/websdr.py and WebSocket/audio protocol from utils/kiwisdr.py.
- Satellite TLE acquisition and orbit-prediction concepts from routes/satellite.py and utils/satellite_predict.py.
- NOAA space-weather provider concepts from routes/space_weather.py.
- ASTM F3411 Remote ID parser reference from utils/drone/remote_id.py.
- Sub-GHz / IR signal-capture analysis from routes/subghz.py, routes/signalid.py and related decoder utilities.

The full 594-record signal database, OUI datasets, frequency tables, station lists, firmware and other third-party data/media assets are not redistributed merely because the source repository is Apache-licensed. Each dataset retains its own provenance and redistribution review. SigID Wiki page content is not copied; Ghost Tap stores only bounded reference metadata, source URLs and query/ranking metadata.
