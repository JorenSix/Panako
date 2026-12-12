# Panako

Panako is a Java acoustic fingerprinting system. Keep changes focused and follow
the surrounding Java style. See `CONTRIBUTING.textile` for contribution guidance
and update `README.textile` in Textile when user-facing behavior changes.
Keep Javadoc concise. Put setup and worked examples in the README.

## Build and verify

Run the Gradle 9.9.4 wrapper with JDK 25 LTS or 27. Keep Java compilation at
`--release 11`. Audio tests require `ffmpeg` and `ffprobe` on PATH.

- `./gradlew testClasses` compiles production and test code without running tests.
- `./gradlew test --tests 'be.panako.tests.PackagedCliTest'` exercises the
  shaded jar with generated audio and temporary databases.
- `./gradlew build` runs the default suite and generates Javadoc.
- `./gradlew build -Pdataset` adds real recordings. CI tests on 11, 17, 21, 25
  and 27. Use `-PtestJava=11` with an installed JDK 11 for the minimum runtime.
- `./gradlew shadowJar` builds `build/libs/panako-*-all.jar`.
  `./gradlew install` builds and installs the executable under `~/.panako`.
  Use `-PpanakoHome=/absolute/temporary/path` for install checks.

`TestData` verifies recordings from `0110.be` against
`src/test/resources/dataset.sha256`. Gradle caches them under
`caches/panako-dataset` in the Gradle user home. After populating the cache,
use `--offline -Pdataset` to repeat the run. Keep offline tests independent
of these recordings. The CLI jar manifest and Gradle tests both specify LMDB
module access. See the README for classpath use.

## Code and compatibility

Production code lives under `src/main/java/be/panako/` and tests under
`src/test/java/be/panako/tests/`.

- `cli/Panako.java` discovers `Application` subclasses by reflection.
  `strategy/Strategy.java` similarly selects a strategy by class name using
  `STRATEGY` (default `OLAF`). Keep discoverable classes constructible without
  arguments. Renaming them can change command or configuration names.
- `strategy/olaf/` and `strategy/panako/` each have event processing,
  fingerprinting, matching and their own `storage/` implementations. For changes
  to hashes, time units or storage formats, check both store and query paths.
  Document any need to rebuild existing indexes or regenerate cached prints.
- Query output has 13 semicolon-separated fields. Keep `printQueryResult` and
  `printQueryResultHeader` in sync. Check `resources/scripts/query_result_helpers/result_line.rb`
  and evaluation scripts before changing field order, units or formatting.

## Configuration and local data

`util/Key.java` defines runtime defaults. `util/Config.java` reads or creates
`config.properties` beside the jar or in the parent of the compiled classes
directory. Override the location with `-Dpanako.config=/path/to/file`.
Check the examples in `resources/defaults/` when changing keys.
Use CLI `KEY=value` overrides for experiments. Set configuration before the
first `Strategy.getInstance()` call because the selected instance is cached.

For manual checks, isolate `user.home` as well as the configuration file.
For new storage tests use disposable LMDB and cache folders for the selected
strategy. Disable both cache reads and writes when checking fresh extraction.
Restore modified settings and close temporary databases after each test.
