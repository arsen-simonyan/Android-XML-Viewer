#!/usr/bin/env bash
set -euo pipefail

package=$1
temporary=$(mktemp -d)
trap 'rm -rf "$temporary"' EXIT
tree="$temporary/app"
dpkg-deb -R "$package" "$tree"
source=$(find "$tree/opt/android-xml-viewer/lib" -maxdepth 1 -type f -name '*.desktop' -print -quit)
test -f "$source"
applications="$tree/usr/share/applications"
mkdir -p "$applications"
entry="$applications/$(basename "$source")"
mv "$source" "$entry"
sed -i -E '/^Exec=/s/( %[fFuU])?$/ %F/; /^Categories=/s/;?$/;/; /^MimeType=/d' "$entry"
printf '%s\n' 'MimeType=application/xml;image/svg+xml;' >> "$entry"
# dpkg owns the menu entry. The jpackage invocations require an already installed desktop environment.
sed -i '/^xdg-desktop-menu /d' "$tree/DEBIAN/postinst" "$tree/DEBIAN/prerm"
if [[ -f "$tree/DEBIAN/md5sums" ]]; then
    path=${entry#"$tree/"}
    previous=${source#"$tree/"}
    (
        cd "$tree"
        awk -v path="$previous" '$2 != path' DEBIAN/md5sums
        md5sum "$path"
    ) > "$temporary/md5sums"
    cat "$temporary/md5sums" > "$tree/DEBIAN/md5sums"
fi
output="$temporary/$(basename "$package")"
dpkg-deb --root-owner-group --build "$tree" "$output"
mv "$output" "$package"
