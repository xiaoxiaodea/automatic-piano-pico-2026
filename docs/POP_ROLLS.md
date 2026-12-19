# Pop piano rolls

The four arrangements occupy program slots 17–20. Search the library for `流行` to find them.
All four include the full piano part and can play with the mechanical band switched off.

| Slot | Title | BPM | Piano notes | Source and arrangement |
| --- | --- | ---: | ---: | --- |
| 17 | Unity | 105 | 2,082 | [TheFatRat](https://www.newgrounds.com/audio/listen/621134), electronic pop with high xylophone answers |
| 18 | Wellerman（水手之歌） | 104 | 1,676 | [Traditional melody](https://jamescarterpiano.com/sheet-music/traditional/wellerman/) with a new pop-rock bass line and an octave chorus |
| 19 | 送别 | 76 | 923 | John P. Ordway's [Dreaming of Home and Mother](https://levysheetmusic.mse.jhu.edu/collection/100/068) arranged as an instrumental ballad |
| 20 | 末班地铁 (Last Train) | 106 | 1,880 | Original AutoPiano city pop composition with syncopated bass and offbeat chords |

**Unity** by TheFatRat is licensed under
[CC BY 3.0](https://creativecommons.org/licenses/by/3.0/).
The arrangement transcribes the lead theme from the [reference recording](https://commons.wikimedia.org/wiki/File:TheFatRat_-_Unity.flac).
It adds a piano accompaniment, a contrasting bridge, transitions and mechanical band parts.
The reference FLAC has SHA-256 `2774c85f32c32ea56a30cf2dc1760dc5c2d23fd85f10910dc73ba803e6bb2d64`.
The app includes generated notes for all four pieces and synthesizes playback locally.
See [audio credits](../THIRD_PARTY_NOTICES.md#audio) for the instrument samples.

## Regeneration

Run `python3 tools/audio/arrange_pop.py` from the AutoPiano root with Python 3.10 or later.
The script contains the scores and uses only the standard library. It writes the four
`demo_*.performance.json` files under `app/src/main/assets/`. The `source.sha256` field
hashes the compact JSON encoding of `[name, bpm, notes]` for each arrangement.

Channels 0, 1 and 2 carry melody, bass and inner voices. Channel 3 marks piano notes
for the xylophone to double one octave higher. The `saloon-pop` generator tag selects
the corresponding drum patterns in `BandArranger`. When changing a score, update its
note count and duration in `BuiltInDemoCatalog` and run the unit tests.
