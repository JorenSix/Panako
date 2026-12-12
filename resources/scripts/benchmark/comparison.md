# Panako CLI benchmark, 12 December 2026

**Java 27 gave the Panako strategy the largest gain.** With the same modernized jar, indexing throughput rose 18% and average batch time per query fell 13% versus Java 11. For the default Olaf strategy, query time stayed within 2 ms and peak query memory fell by about 40 MiB.

On Java 11 alone, changing jars made little difference to plain-file indexing. The modernized jar took about 100 ms longer to return its first match for both strategies. This matters when invoking the CLI once per excerpt. Passing a list of files spreads startup time across queries.

## Median measurements

| Workload | Jar / Java | Store × | Batch ms/query | First ms | Gap ms | Store peak MiB | Query peak MiB |
|---|---|---:|---:|---:|---:|---:|---:|
| Olaf | Master / 11 | 215.2 | 123.4 | 537.1 | 104.5 | 248.1 | 248.4 |
| Olaf | New / 11 | 218.5 | 125.7 | 639.7 | 102.4 | 245.1 | 247.0 |
| Olaf | New / 27 | 219.6 | 124.4 | 608.6 | 102.8 | 227.6 | 207.5 |
| Panako | Master / 11 | 103.6 | 209.3 | 766.1 | 185.8 | 388.7 | 295.9 |
| Panako | New / 11 | 104.1 | 216.0 | 867.5 | 188.4 | 389.0 | 291.5 |
| Panako | New / 27 | 122.9 | 187.7 | 822.3 | 160.4 | 362.3 | 291.2 |
| Olaf OTA | Master / 11 | 221.3 | 124.3 | 544.8 | 104.0 | 244.3 | 245.9 |
| Olaf OTA | New / 11 | 213.3 | 127.9 | 661.1 | 103.1 | 245.7 | 242.5 |
| Olaf OTA | New / 27 | 216.4 | 124.2 | 604.5 | 102.8 | 222.8 | 209.4 |

## Recognition and startup

All 675 decisions across 75 cases agreed with expectations, including 270 known matches and 405 correct rejections. Within each workload all nine trials produced identical normalized rows and fingerprint counts. Olaf indexed 55,233 fingerprints, Panako 37,566 and Olaf OTA 28,510.

A [separate startup check](results/startup.csv) reused one Olaf index built by the new jar on Java 11. Five configurations rotated through five positions, each querying the plain excerpt for 11266 in a fresh JVM. All 25 results agreed. The baseline used the external library as above. For the new jar, compare default loading with `-Dlmdbjava.native.lib=/absolute/path/to/liblmdb.dylib` before `-jar`, using the same extracted binary.

Median first-result time on Java 11 fell from 660 to 533 ms with the external library, against 545 ms for master. On Java 27 it fell from 604 to 502 ms. This points to the bundled library loading path as a major contributor to startup time on this Mac. The experiment does not isolate individual loading steps.

## How to read the measurements

Each cell is the median of three fresh trials. The raw [trial data](results/2026-12-12.csv) includes timings, counts and a digest of the 25 result rows per trial. See [reproduction instructions](benchmark.textile).

- **Store ×** is 1,509.18 seconds of reference audio divided by the time to run one store command on ten recordings. Higher is better.
- **Batch ms/query** divides the total wall time of one 25-file query command by 25, including startup and shutdown. Lower is better.
- **First ms** measures from launching the query JVM to receiving its first result. **Gap ms** is the median time between subsequent results from the same sequential process. The gap helps separate startup costs from ongoing work.
- **Peak MiB** measures resident memory for each Java process via `wait4`. It includes native allocations and resident mapped pages. It does not sum the memory of FFmpeg subprocesses.

## Workload and controls

The runs used an 11-core Apple M3 Pro with 36 GiB of RAM, macOS 15.7.5 and FFmpeg 9.1. Master was `f1248f7` built with Gradle 7.2 and Temurin 11.0.31. The new jar was `326f8be` built with Gradle 9.9.4 and Homebrew OpenJDK 27.0.1.1. Both jars ran on the same Java 11 installation. The new jar also ran on Java 27. The original jar lacks an Apple silicon LMDB binary, so the baseline used the same native library bundled with the new jar.

Each trial used an empty LMDB index, a fresh configuration, one Panako worker, a 256–512 MiB heap and one result per query. Fingerprint cache reads and writes were disabled. Each mode rotated the three configurations through all three positions. This measures a local CLI workload with normal OS filesystem caching. Three observations give limited precision, and ten recordings cannot establish performance at production index sizes.

The [fixture manifest](../../../src/test/resources/dataset.sha256) covers ten references, 25 plain excerpts and 25 over-the-air recordings. Both Java strategies ran the plain set. Olaf OTA used the same noisy-query settings as [DatasetTest](../../../src/test/java/be/panako/tests/DatasetTest.java), with two event points per fingerprint, histogram fallback and 0.30 minimum coverage. It used the same clean references. The speed difference between the two Olaf modes includes this settings change.

Each set has ten known excerpts and fifteen absent tracks. The offset check allows 3.5 seconds and excludes the repeating track 1071559. The result digest includes that track and all 13 fields for every query, with paths reduced to filenames and field whitespace trimmed.
