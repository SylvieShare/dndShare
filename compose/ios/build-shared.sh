#!/bin/sh
set -eu

cd "$SRCROOT/.."
export PATH="/opt/homebrew/bin:/usr/local/go/bin:/usr/local/bin:$PATH"
python3 engine/build.py ios "build/ios-engine/$PLATFORM_NAME" "$PLATFORM_NAME" "$IPHONEOS_DEPLOYMENT_TARGET"

if [ "${OVERRIDE_KOTLIN_BUILD_IDE_SUPPORTED:-NO}" != YES ]; then
    set -- -PiosOnly=true
    # Kotlin/Native runs release optimisation inside the Gradle JVM.
    if [ "$CONFIGURATION" = Release ]; then
        set -- "$@" --max-workers=2 "-Dorg.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8"
    fi
    sh gradlew "$@" :shared:embedAndSignAppleFrameworkForXcode
fi
