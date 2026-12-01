#!/usr/bin/env bash
set -euo pipefail

# Single upstream pin. Generated assets never edited in Kanarek.
readonly source_commit="786a0f89a4509da5d04a22bc78887c747b0110b1"
readonly destination="app/src/main/assets/benches"
# Reproducible portable outputs independently verified on two CI runs.
# Updating the source pin requires reviewing all three generated hashes.
declare -Ar expected_sha256=(
  [codebench]="e41729f1e5deac901cc404e65df33f9d0e2f039b219854186c54be93199743a1"
  [docbench]="de55e91d2ea4d4fab52470713150ef308cfcef82882d7de5fcb95e954586c1e4"
  [streambench]="2185839084513374edc1d2f40fee03fb8faba508390eb9d4af004acf2a8b4da3"
)
readonly scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT

git init -q "$scratch/source"
git -C "$scratch/source" remote add origin https://github.com/travnie/twojstar.git
git -C "$scratch/source" fetch -q --depth 1 origin "$source_commit"
test "$(git -C "$scratch/source" rev-parse FETCH_HEAD)" = "$source_commit"
git -C "$scratch/source" checkout -q --detach FETCH_HEAD
(
  cd "$scratch/source/benches"
  npm ci --no-audit --no-fund
  for bench in codebench docbench streambench; do
    npm run "build:$bench"
  done
)
# Check all digests before staging anything, so a failure never leaves a mixed asset set. Every
# mismatch is reported, so a pin update needs one run to see all new digests.
mismatch=0
for bench in codebench docbench streambench; do
  asset="$scratch/source/benches/$bench/public/portable.html"
  test -s "$asset"
  actual_sha256="$(sha256sum "$asset" | cut -d ' ' -f1)"
  if [[ "$actual_sha256" != "${expected_sha256[$bench]}" ]]; then
    echo "Unexpected $bench portable.html digest: $actual_sha256" >&2
    mismatch=1
  fi
done
((mismatch == 0)) || exit 1
for bench in codebench docbench streambench; do
  asset="$scratch/source/benches/$bench/public/portable.html"
  mkdir -p "$destination/$bench"
  cp "$asset" "$destination/$bench/portable.html"
  cp "$scratch/source/benches/LICENSE" "$destination/$bench/LICENSE"
  cp "$scratch/source/benches/$bench/THIRD_PARTY_NOTICES.md" "$destination/$bench/THIRD_PARTY_NOTICES.md"
  printf '%s\n' "$source_commit" > "$destination/$bench/SOURCE_COMMIT"
  sha256sum "$destination/$bench/portable.html"
done
node .github/scripts/check-docbench-ingress.mjs "$scratch/source/benches/docbench/public/file-store.mjs" < "$destination/docbench/portable.html"
(
  cd "$destination"
  sha256sum codebench/portable.html docbench/portable.html streambench/portable.html > SHA256SUMS
)
