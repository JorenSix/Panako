#!/usr/bin/env bash
# Build the release locally. Publishing requires an explicit destination.
set -euo pipefail
cd "$(dirname "$0")/../.."
./gradlew clean build -Pdataset
(cd resources/scripts && ruby docs2html.rb)

jars=(build/libs/panako-*-all.jar)
[[ ${#jars[@]} == 1 && -f ${jars[0]} ]]
version=${jars[0]#build/libs/panako-}
version=${version%-all.jar}
release="build/releases/Panako-$version"
mkdir -p "$release/media"
cp build/libs/panako-"$version"*.jar resources/scripts/readme.html "$release/"
cp resources/media/*.svg "$release/media/"
cp -R build/docs/javadoc "$release/"
echo "Prepared $release"

if [[ -n ${PANAKO_RELEASE_DESTINATION:-} ]]; then
    scp -r "$release" "$PANAKO_RELEASE_DESTINATION"
fi
