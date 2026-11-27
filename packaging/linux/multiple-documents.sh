#!/usr/bin/env bash
set -euo pipefail

package=$1
temporary=$(mktemp -d)
trap 'rm -rf "$temporary"' EXIT
tree="$temporary/app"
dpkg-deb -R "$package" "$tree"
entry=$(find "$tree/opt/android-xml-viewer/lib" -maxdepth 1 -type f -name '*.desktop' -print -quit)
test -f "$entry"
sed -i -E '/^Exec=/s/( %[fFuU])?$/ %F/; /^(MimeType|Categories)=/s/;?$/;/' "$entry"
if [[ -f "$tree/DEBIAN/md5sums" ]]; then
    path=${entry#"$tree/"}
    (
        cd "$tree"
        awk -v path="$path" '$2 != path' DEBIAN/md5sums
        md5sum "$path"
    ) > "$temporary/md5sums"
    cat "$temporary/md5sums" > "$tree/DEBIAN/md5sums"
fi
output="$temporary/$(basename "$package")"
dpkg-deb --root-owner-group --build "$tree" "$output"
mv "$output" "$package"
