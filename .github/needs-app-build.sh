#!/usr/bin/env bash
# Says whether a change can affect the apps: needs-app-build.sh <from> <to> prints apps=true or apps=false.
# The website, the wording and the pictures aren't part of any app, so changing only those skips the slow
# app builds. The tests still run. Anything not listed here, or any doubt, builds the apps.
set -euo pipefail
from=${1:-} to=${2:-HEAD}
if ! git cat-file -e "$from^{commit}" 2>/dev/null; then echo "apps=true"; exit 0; fi
files=$(git diff --name-only --no-renames "$from" "$to")
[ -n "$files" ] || { echo "apps=true"; exit 0; }
while IFS= read -r f; do
  case $f in
    README.md|PRIVACY.md|SECURITY.md|CREDITS.md|CHANGELOG.md|CLAUDE.md|LICENSE|wrangler.toml) ;;
    docs/*|shots/*|site/*|site-src/*|library/*|functions/*) ;;
    # The drawings and scripts behind the website. The icons the apps use are directly in art/, and still build.
    art/owl/*|art/mark/*|art/night/*|art/web/*|third_party/*/OFL.txt|.gitignore) ;;
    .github/ISSUE_TEMPLATE/*|.github/FUNDING.yml|.github/dependabot.yml|.github/workflows/github-page.yml|.github/workflows/publish-site.yml|.github/publish.mjs) ;;
    *) echo "apps=true"; exit 0 ;;
  esac
done <<< "$files"
echo "apps=false"
