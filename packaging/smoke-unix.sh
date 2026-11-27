#!/usr/bin/env bash
set -euo pipefail

package_file=$1
workspace=$PWD
temporary=$(mktemp -d)
cleanup() {
    if [[ $package_file == *.dmg ]]; then
        hdiutil detach "$temporary/mount" -quiet || true
    fi
    rm -rf "$temporary"
}
trap cleanup EXIT
if [[ $package_file == *.deb ]]; then
    dpkg-deb --contents "$package_file" > "$temporary/package.list"
    dpkg-deb -x "$package_file" "$temporary"
    entry=$(find "$temporary/usr/share/applications" -type f -name '*.desktop' -print -quit)
    test -f "$entry"
    grep -Eq '^MimeType=.*application/xml' "$entry"
    grep -Eq '^MimeType=.*image/svg\+xml' "$entry"
    grep -Eq '^Exec=.*%[FU]' "$entry"
    test "$(dpkg-deb -f "$package_file" Version)" = "${APP_VERSION:-1.1.0}"
    launcher="$temporary/opt/android-xml-viewer/bin/Android XML Viewer"
    runtime="$temporary/opt/android-xml-viewer/lib/runtime"
    verify_architecture="linux"
else
    mkdir "$temporary/mount"
    hdiutil attach "$package_file" -readonly -nobrowse -mountpoint "$temporary/mount" -quiet
    app="$temporary/mount/Android XML Viewer.app"
    launcher="$app/Contents/MacOS/Android XML Viewer"
    runtime="$app/Contents/runtime/Contents/Home"
    plutil -lint "$app/Contents/Info.plist"
    plutil -extract CFBundleDocumentTypes xml1 -o - "$app/Contents/Info.plist" | grep 'public.xml'
    test "$(plutil -extract CFBundleShortVersionString raw "$app/Contents/Info.plist")" = "${APP_VERSION:-1.1.0}"
    verify_architecture="mac"
fi

test -x "$launcher"
test -s "$runtime/lib/modules"
bundle=$(find "$temporary" -type f -name build.prop -path '*/layout-engine/layoutlib/runtime/build.prop' -print -quit)
test -n "$bundle"
bundle=${bundle%/layoutlib/runtime/build.prop}
test -s "$bundle/layoutlib/runtime/data/fonts/fonts.xml"
test -s "$bundle/layoutlib/framework/res/values/attrs.xml"
find "$bundle/lib" -maxdepth 1 -type f -name 'paparazzi-*.jar' | grep .
find "$bundle/layoutlib/runtime/licenses" -type f | grep .
layout="$workspace/samples/demo/res/layout/hello.xml"
# Force smoke testing against the bundled Java runtime. Linux also isolates the process from the network.
if [[ $verify_architecture == linux ]]; then
    if unshare -Urn true 2>/dev/null; then
        unshare -Urn env -u JAVA_HOME -u ANDROID_HOME -u ANDROID_SDK_ROOT PATH=/nonexistent "$launcher" --smoke-render "$layout" "$temporary/render.png"
    else
        sudo unshare --net -- runuser -u "$USER" -- env -u JAVA_HOME -u ANDROID_HOME -u ANDROID_SDK_ROOT PATH=/nonexistent "$launcher" --smoke-render "$layout" "$temporary/render.png"
    fi
else
    env -u JAVA_HOME -u ANDROID_HOME -u ANDROID_SDK_ROOT PATH=/usr/bin:/bin "$launcher" --smoke-render "$layout" "$temporary/render.png"
fi
java "$workspace/packaging/VerifyPng.java" "$temporary/render.png"
if [[ -n ${SMOKE_PNG:-} ]]; then cp "$temporary/render.png" "$SMOKE_PNG"; fi
