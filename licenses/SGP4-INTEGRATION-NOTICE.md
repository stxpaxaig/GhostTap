# SGP4 satellite propagation integration

- Java SGP4/SDP4 source: https://github.com/neosensory/tle-prediction-engine
- Upstream branch: master
- Upstream tree commit: 994ce5ca0a5e55695e3c196b3ac42d2376d2b360
- Upstream repository license: Apache-2.0 (full text in SG...NEOSENSORY-APACHE-2.0.txt).
- Underlying SGP4 source lineage: aholinch/sgp4, dedicated to the public domain under The Unlicense (full text in SGP4-AHOLINCH-UNLICENSE.txt), based on Vallado's SGP4 reference work.
- Files vendored: Sgp4.java, Tle.java, ElsetRec.java.
- Package relocated to com.ghosttap.core.intel.orbit.sgp4.
- Modification: Tle.parseEpoch now constructs a UTC GregorianCalendar without mutating the process-wide default timezone. This avoids changing timezone behavior for the rest of the Android application.
- Ghost Tap will validate propagation against the upstream SGP4 verification vectors before pass predictions are treated as usable.
