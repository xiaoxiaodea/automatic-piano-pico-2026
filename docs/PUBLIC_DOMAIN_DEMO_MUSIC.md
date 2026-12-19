# Public-domain demo music

Fourteen built-in demos contain normalized note and timing data from the
[MuseTrainer public-domain MusicXML library](https://github.com/musetrainer/library)
at commit
[`9128876f6164d96997c877a2be843349a32bdabb`](https://github.com/musetrainer/library/tree/9128876f6164d96997c877a2be843349a32bdabb/scores).
The source catalog describes the collection as public domain, and the underlying
compositions are by composers whose copyright terms have expired.

The app bundles only generated Performance JSON files. It does not bundle the
source MIDI and MXL files or third-party audio recordings. Playback is synthesized by
the app; the piano sample-bank license is documented separately in
`THIRD_PARTY_NOTICES.md`.

## Roll 09 · Maple Leaf Rag

Scott Joplin's [Maple Leaf Rag](https://www.mutopiaproject.org/cgibin/piece-info.cgi?id=23)
uses the public-domain Mutopia edition by Chris Sawer, dated 2011-11-13.
The [MIDI file](https://www.mutopiaproject.org/ftp/JoplinS/maple/maple.mid)
has SHA-256 `3dd712a85fabd267f5a2cee5cb23af4683408c2f29b8814721844498f1ee4f66`.
With mido 1.3.3 installed, run
`python3 tools/audio/arrange_maple_leaf.py /path/to/maple.mid` from this app directory.

The saloon arrangement keeps the pickup, both staves and all 2,566 piano notes.
It sets a 108 BPM march tempo, shapes the velocity and release of each voice
and leaves a short lead-in for the pickup in measure zero. The generated
`demo_maple_leaf_rag.performance.json` carries the `saloon-ragtime` tag.
The band uses that tag and a steady 2/4 grid to add percussion and xylophone
replies at load time. The piano part also plays on its own.

## Roll 13 · Pathétique Sonata, Op. 13

This roll plays all three movements of Beethoven's Sonata No. 8, using Chris Sawer's public-domain Mutopia editions.
The MIDI files are identified by SHA-256 below.

| Movement | MIDI | SHA-256 |
| --- | --- | --- |
| [Grave – Allegro molto e con brio](https://www.mutopiaproject.org/cgibin/piece-info.cgi?id=299) | [pathetique-1.mid](https://www.mutopiaproject.org/ftp/BeethovenLv/O13/pathetique-1/pathetique-1.mid) | `cfe2b012227077a304a0ed282a98dceaca6a73bd0fb4d3f2249ac4bacbe30121` |
| [Adagio cantabile](https://www.mutopiaproject.org/cgibin/piece-info.cgi?id=295) | [pathetique-2.mid](https://www.mutopiaproject.org/ftp/BeethovenLv/O13/pathetique-2/pathetique-2.mid) | `92c685ca98001473bcc21fa98110cc125ab489c1bf49be185e062d204a268492` |
| [Rondo](https://www.mutopiaproject.org/cgibin/piece-info.cgi?id=296) | [pathetique-3.mid](https://www.mutopiaproject.org/ftp/BeethovenLv/O13/pathetique-3/pathetique-3.mid) | `e0e27f158b9eac0747569f0e4096c96c54a5eba425c567b368523afef2190797` |

With mido 1.3.3 installed, put the three MIDI files in a directory and run
`python3 tools/audio/arrange_pathetique.py /path/to/directory`.
The roll digest covers the three original MIDI files concatenated in movement order.
The first MIDI encodes an empty typesetting bar and both endings in succession.
The generator follows the first movement's [written repeat and endings](https://www.mutopiaproject.org/ftp/BeethovenLv/O13/pathetique-1/pathetique-1.ly).
It keeps the score tempi, adds short breaths between movements, and voices the melody and bass independently.
The second movement starts at 476.451 s and the finale's pickup starts at 721.659 s.

## Rolls 14–16 · Long works

- Mozart's theme and twelve variations use the written repeats, including the change of tempo in the Adagio. The converter expands 325 printed measures to 635 played measures.
- Chopin's first ballade retains 262 measures. For this edition only, align four tied voices in measures 37–39, move the last tie stop into the preceding voice's forward space, and give the grace chords in 170–172 and tied grace notes in 256–257 one eighth of a quarter note from the following chord. Align the tuplets in measures 246, 247, 249 and 253 to their bar lengths by rounding cumulative onsets to the nearest division. Remove the compensating backup after the rest in 247 and the redundant zero backups and two-division forwards in 253.
- Bach's piano transcription retains the Toccata and Fugue with its complete tempo map. The default arrangement leaves the drums silent for this free-tempo piece.
- For Chopin and Bach, voices striking the same key at exactly the same time share a single attack at the stronger velocity and hold until the later release. This merges 158 and 25 redundant attacks respectively.

## MusicXML source manifest

| Built-in piece | Source MXL | Source SHA-256 | Generated asset |
| --- | --- | --- | --- |
| Für Elise — Ludwig van Beethoven | `Fur_Elise_Easy_Piano.mxl` | `44efa40c1c927ba0d0ca89acd0d3659dcb4760a885b2054de0b8f4d4a763ab40` | `demo_fur_elise.performance.json` |
| Rondo alla Turca — Wolfgang Amadeus Mozart | `Piano_Sonata_No._11_K._331_3rd_Movement_Rondo_alla_Turca.mxl` | `fecc02bf1ba2ce6c45977a2c614afe17ba1bdc59eb30de098401ce5fb031af83` | `demo_rondo_alla_turca.performance.json` |
| Prelude in C Major, BWV 846 — J. S. Bach | `Prelude_I_in_C_major_BWV_846_-_Well_Tempered_Clavier_First_Book.mxl` | `286535dfb99cf841bfa9848e4cd71ddb2339c476a123971cb326b3d85e410018` | `demo_bach_prelude_c_major.performance.json` |
| Moonlight Sonata I — Ludwig van Beethoven | `Sonate_No._14_Moonlight_1st_Movement.mxl` | `720157f962523207a783d40e5c6573a131f943b38b73bd563f695a05bc3a4f78` | `demo_moonlight_sonata_1.performance.json` |
| Nocturne Op. 9 No. 2 — Frédéric Chopin | `Nocturne_in_E-flat_Major_Op._9_No._2_Easy.mxl` | `14200f6a8765c00b5235c3bc1f5f4f577370e29fb669d73b7c7c443b47505fa9` | `demo_nocturne_op9_no2.performance.json` |
| Clair de Lune — Claude Debussy | `Clair_de_Lune__Debussy.mxl` | `1c2b0c329295a2b1cd1387f18a063fbb5672721574dbd32cf91a5daf0f551072` | `demo_clair_de_lune.performance.json` |
| The Entertainer — Scott Joplin | `The_Entertainer_-_Scott_Joplin_-_1902.mxl` | `e11fc1386747c1dd5d1ca352b65da23653d15d241aee17a2f42354c14f61eba7` | `demo_the_entertainer.performance.json` |
| Canon in D — Johann Pachelbel | `Canon_in_D.mxl` | `23762273abf1d6bd7001c89dc620bee6accf0045573078e2865e086df2f1bb14` | `demo_canon_in_d.performance.json` |
| Swan Lake Theme — Pyotr Ilyich Tchaikovsky | `Swan_Lake.mxl` | `5118e682a0b09e2b6e5107b3138edae211f6f63752fdd5ce7bd1ade55c7258b1` | `demo_swan_lake.performance.json` |
| Ode to Joy — Ludwig van Beethoven | `Ode_to_Joy_Easy_variation.mxl` | `96e7b89cd7509749e554f8e7aaa4e566a33fdc9b7968115ed44b96da8c2f12b1` | `demo_ode_to_joy.performance.json` |
| Flight of the Bumblebee — Nikolai Rimsky-Korsakov | [`Flight_of_the_Bumblebee.mxl`](https://github.com/musetrainer/library/blob/9128876f6164d96997c877a2be843349a32bdabb/scores/Flight_of_the_Bumblebee.mxl) | `05e65c9bd597f9e60996066beec6b1a775ed1e0d635e7c811dfb116657ea1a51` | `demo_flight_of_the_bumblebee.performance.json` |
| Twelve Variations, K. 265 — Wolfgang Amadeus Mozart | [`12_Variations_of_Twinkle_Twinkle_Little_Star.mxl`](https://github.com/musetrainer/library/blob/9128876f6164d96997c877a2be843349a32bdabb/scores/12_Variations_of_Twinkle_Twinkle_Little_Star.mxl) | `e82399bf868a9d8f93e1d9b5999bb231591e03257a7e2971cc379d3690b74112` | `demo_mozart_variations_k265.performance.json` |
| Ballade No. 1 in G Minor, Op. 23 — Frédéric Chopin | [`Chopin_-_Ballade_no._1_in_G_minor_Op._23.mxl`](https://github.com/musetrainer/library/blob/9128876f6164d96997c877a2be843349a32bdabb/scores/Chopin_-_Ballade_no._1_in_G_minor_Op._23.mxl) | `2badc459bef62413448a93dda8f86598dd93d35f8f81c287f355737090e174de` | `demo_chopin_ballade_no_1.performance.json` |
| Toccata and Fugue in D Minor, BWV 565 — J. S. Bach | [`Bach_Toccata_and_Fugue_in_D_Minor_Piano_solo.mxl`](https://github.com/musetrainer/library/blob/9128876f6164d96997c877a2be843349a32bdabb/scores/Bach_Toccata_and_Fugue_in_D_Minor_Piano_solo.mxl) | `504e160a588bf1b7cff067dd6855720f0e694830e4fa1c945bd5a1e1265a15b2` | `demo_bach_toccata_fugue_d_minor.performance.json` |

## Normalization notes

- Roll 12 keeps the 101 measures, 144 BPM tempo and 1,139 notes of the two-staff
  piano edition of *Flight of the Bumblebee*. Its source digest selects a 2/4 drum part
  and a xylophone line that follows the running eighths and joins the sixteenths
  at the end of each four-bar phrase.

- Each of the fourteen MusicXML scores was converted with the repository's
  `automatic-piano-musicxml` converter version `2.0.0`, then parsed again by
  the strict Performance JSON parser.
- Standard MusicXML document declarations were removed before conversion
  because the converter deliberately rejects external DTD declarations.
- The source exports for Clair de Lune and The Entertainer contain inconsistent
  tie start/stop data. Tie markup was removed for those two conversions while
  retaining the written pitches, note onsets, durations, staffs, and hands.
- Engraving-only layout data and unsupported dynamic presentation metadata are
  not part of the playback format.
