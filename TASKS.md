# Tasks for modernizing Panako

**Goal** — Build with modern Gradle and JDK 27 while keeping Java 11 runtime compatibility, reliable audio recognition and accurate documentation.

**Done means**
- Clean build and Javadoc, runnable installed CLI, and repeatable functional tests on Java 11 and modern JDKs.
- Dependencies reviewed, GitHub workflow checked and exercised locally, documented commands and API verified.

**Stop and ask only when**
- A decision requires user input, a failure remains unexplained, or an action would be destructive, publish externally or change the user's environment.

**Out of scope / constraints**
- Keep Java 11 API and bytecode compatibility, index formats and query output. Stack local branches in order. Leave master and remote refs alone.

## Plan

- [x] 01-gradle — verify wrapper checksum, JDK 27 build, Java 11 bytecode, install and CI configuration.
- [x] 02-dependencies — resolve runtime and test dependencies, verify native storage and audio on old and new JDKs.
- [x] 03-ffmpeg — modernize decoding and duration probing. Verify paths, clips, malformed input and fallback.
- [x] 04-tests — isolate state, exercise offline and real audio matching, CLI, storage and regressions across runtimes.
- [x] 05-cli — exercise documented help, in-memory comparison, monitoring and print behavior, and fix inconsistencies.
- [x] 06-packaging — verify the LTS builder, launcher, clean install, and a Docker image built from this checkout.
- [x] 07-docs — align README, CLI help, build scripts, agent instructions and API docs. Run examples and Javadoc.
- [x] Verify clean build, workflow, runtime matrix and final diff.

## Discovered

- [x] Keep Javadoc short, with usage examples in the README. Check generated API pages and warnings.

- [x] Align the Gradle test JVM with the jar module access flags. Both LMDB delete handlers read the store queue. Test actual removal and fix both.

- [x] Replace the failed panako.be test download path. Check available recordings and preserve recognition assertions.

## Blocked on user

None.

## Unconfirmed

Hosted Actions was not triggered. Verified the action references, ran actionlint and reproduced the build commands locally without publishing.

## Log

- Original Gradle 7.2 compiled on Java 11. Gradle 9.9.4 starts on JDK 27.
- Verified Gradle wrapper checksum, actionlint, action references and Temurin 27 availability. JDK 27 built the jar with class version 55, and Java 11 ran the installed jar.
- Fixture audit verified 60 downloads from https://0110.be/releases/Panako/Panako-test-dataset/ and all 35 local matches. Docs audit identified stale defaults, CLI examples, output units and help.
- Switched from the LMDB fork to upstream 0.9.4, SLF4J 2.0.20 and JUnit 5.14.5. TarsosDSP 2.5, JGaborator 0.7 and Reflections 0.10.2 remain the published stable versions in the configured repositories. JUnit 5 retains Java 11 support.
- Java 11 and 27 queried the same LMDB indexes and agreed on track 11266 at 69.264 s (Olaf) and 69.883 s (Panako). JDK 27 warns about LMDB's internal Unsafe use. Disabling it causes an initialization error.
- FFmpeg 9.1 passed four focused tests for literal paths, resampling, seeking, probe failure, corrupt input and monitoring boundaries. Query results matched the pre-change offsets and scores on both indexes.
- Both selective delete tests reproduced two surviving hits instead of one before the fix. Both now pass, along with cache cleanup and separate-process CLI round trips. Corrected the inverted CLI existence check, Panako cache deletion and a file-hash handle leak.
- Verified all 60 fixture checksums, then ran 75 query cases per runtime. The original build required an external arm64 LMDB library. With that supplied, Java 11 built indexes for both strategies which yielded byte-identical result rows in the new JDK 27 CLI.
- The full dataset build passed on Java 11 and 17. Separate JVMs exercised actual shaded jar startup and cached store, duplicate detection, query, delete, no-match and second delete. The full five-runtime matrix is a separate final gate.
- Full builds passed on Java 11, 17, 21, 25 and 27 using JDK 27, and in a Linux amd64 Temurin 27 container. CLI tests now cover help prefixes, isolated comparison, silence, metadata, identifier and monitor output. The offline suite passed after CLI cleanup.
- Verified a JDK 25 build with the full Java 11 suite. The CI jobs now build on JDK 25 for LTS tests and JDK 27 for the current release. actionlint passed. The path-safe launcher preserved existing config and logs across reinstalls. The Linux arm64 Docker image built from this checkout and matched both strategies on Temurin 11 and FFmpeg 6.1.
- The release script now prepares a local versioned directory. It no longer deletes remote directories. Copying a release requires an explicit destination. Local staging produced four jars, media, Javadoc and HTML. No files were uploaded.
- Compiled the README example with --release 11 and ran it on Java 11 and 27. Both identified 11266. Checked config keys, HTML anchors, launcher examples and generated Javadoc pages. Shortened API comments and resolved the Javadoc warnings on JDK 25 and 27.
- Final clean matrix with -Pdataset and --warning-mode fail passed on 11, 17, 21, 25 and 27. Each XML report set recorded 18 tests, zero failures, errors or skips. Logs showed 30 stores and 75 dataset queries per runtime. All base jar classes were Java 11 or older. Final diff checks passed.

## 08-benchmark

Compare master and the modernized jar before further performance changes. Keep databases temporary and leave the large-corpus scaling benchmark intact.

- [x] Verify the 60 recordings and identical native LMDB library on Apple silicon.
- [x] Run three rotations of master on Java 11 and the new jar on Java 11 and 27 for Olaf, Panako and Olaf over the air.
- [x] Compare indexing, per-query time, peak memory, fingerprint counts and complete normalized results. Record the measurements and reproduction steps.

All 27 trials agreed on 675 decisions and normalized rows within each workload. The 25 additional single-query runs showed a 102–127 ms startup saving with an external copy of the bundled library. See [measurements and controls](resources/scripts/benchmark/comparison.md).

## 09-storage

Audit both LMDB implementations. Keep native loading and the on-disk format unchanged.

- [x] Check transaction lifetimes, worker isolation and error propagation. Reproduce failures using temporary indexes.
- [x] Fix confirmed defects with regression tests for both strategies.
- [x] Verify on Java 11 and 27 with the dataset and review the diff.

### Discovered
- Five failing regression cases confirmed stale Olaf results after clear, unrelated file loss in the Panako index and both caches, cross-worker cancellation, failed query replay and swallowed LMDB errors. All runs used temporary directories.
- Both strategies now clear their named databases transactionally and filter cache entries by resource filename. Each worker drains only its own queues. LMDB failures propagate and cursors close on exceptions.
- Full offline dataset builds passed on Java 11 and 27 with 24 tests each, no skips and no failures. The Java 27 CLI matched the benchmark fingerprints and normalized rows across all 75 queries. Diff checks passed.
- LMDBJava 0.9.4 still emits a Java 27 Unsafe warning. Native library loading and storage formats are unchanged. Cache changes and LMDB transactions remain separate operations.

## 10-ffmpeg

Audit decoder and probe subprocesses without changing audio settings, native loading or storage. Existing stop rules apply.

- [x] Inspect lifecycle and reproduce failures with bounded local tests.
- [x] Fix confirmed defects and verify error paths and successful decoding.
- [x] Run dataset builds on Java 11 and 27, compare normalized results and review the diff.

### Discovered
- All four parallel CLI commands discarded worker exceptions. Five packaged CLI cases returned success for failed decoding, including a mixed batch. A verbose probe exceeded the five-second regression bound because the parent waited before reading its pipe.
- Drain up to 129 probe bytes while the process runs. Fall back to decoded PCM for more than 128 bytes, invalid output, nonzero status or timeout. Verified partial output failure and child termination after a processor exception.
- Parallel commands now wait for submitted tasks and surface failures. Single-worker execution still stops at the first error. Updated the README.
- Both offline dataset builds passed 32 tests without skips on Java 11 and 27. The Java 27 jar matched all 75 normalized result rows and fingerprint counts from the benchmark. Diff checks passed.
