# SatNOGS DB data attribution

Ghost Tap queries the public SatNOGS DB transmitter API:

- API: https://db.satnogs.org/api/transmitters/
- Project / publisher: Libre Space Foundation — https://db.satnogs.org/about/
- Data license: Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA 4.0)
- License text: https://creativecommons.org/licenses/by-sa/4.0/legalcode
- Required attribution: **SatNOGS DB (Libre Space Foundation), CC BY-SA 4.0**

The SatNOGS DB describes its transmitter catalogue as community-contributed data. Ghost Tap fetches only the records for a requested NORAD catalog ID at runtime; it does not bundle a bulk copy of the database. Returned transmitter records are retained as attributed REFERENCE evidence with their license metadata. If a substantial adapted database is redistributed, the CC BY-SA share-alike terms must be respected.

The records may be stale, unconfirmed, inactive, or inaccurate. They are not proof of a live transmission. Uplink frequencies are displayed as catalog information only; this provider does not transmit.
