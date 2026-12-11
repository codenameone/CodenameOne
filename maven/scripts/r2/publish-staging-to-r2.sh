#!/usr/bin/env bash
#
# Uploads a central-publishing staging tree to the Codename One R2 Maven
# repository (https://repo.codenameone.com/maven2).
#
# central-publishing-maven-plugin stages every module's artifacts into
# <topLevelBuildDir>/central-staging in standard Maven layout, with MD5, SHA-1,
# SHA-256 and SHA-512 checksums and .asc signatures already generated, *before*
# it uploads anything to Central. That directory is exactly what R2 needs, and
# it exists even when the Central upload fails -- so this runs independently of
# whether Central accepted the release.
#
# Usage: publish-staging-to-r2.sh <staging-dir> [<staging-dir> ...]
#
# Required environment:
#   R2_ACCOUNT_ID          Cloudflare account id (forms the S3 endpoint)
#   R2_ACCESS_KEY_ID       R2 API token access key
#   R2_SECRET_ACCESS_KEY   R2 API token secret
#   R2_BUCKET              bucket name, e.g. cn1-maven
# Optional:
#   R2_ALLOW_OVERWRITE=1   permit replacing an existing object whose bytes differ
#   R2_RELEASE_VERSION     the version being released (defaults to GITHUB_REF_NAME);
#                          its objects may be replaced until it is marked complete
#
set -euo pipefail

: "${R2_ACCOUNT_ID:?R2_ACCOUNT_ID is required}"
: "${R2_ACCESS_KEY_ID:?R2_ACCESS_KEY_ID is required}"
: "${R2_SECRET_ACCESS_KEY:?R2_SECRET_ACCESS_KEY is required}"
: "${R2_BUCKET:?R2_BUCKET is required}"

if [ "$#" -lt 1 ]; then
    echo "usage: $0 <staging-dir> [<staging-dir> ...]" >&2
    exit 2
fi

export AWS_ACCESS_KEY_ID="$R2_ACCESS_KEY_ID"
export AWS_SECRET_ACCESS_KEY="$R2_SECRET_ACCESS_KEY"
export AWS_DEFAULT_REGION=auto
# R2 rejects the CRC checksums recent aws-cli v2 releases send by default.
export AWS_REQUEST_CHECKSUM_CALCULATION=when_required
export AWS_RESPONSE_CHECKSUM_VALIDATION=when_required

ENDPOINT="https://${R2_ACCOUNT_ID}.r2.cloudflarestorage.com"
IMMUTABLE='public, max-age=31536000, immutable'

uploaded=0

for dir in "$@"; do
    # A caller asks for a specific staging tree, so its absence means the build that
    # should have produced it failed. Skipping would report success, let the workflow's
    # object check pass against artifacts left by an earlier partial upload, and let the
    # release be marked complete without this component.
    if [ ! -d "$dir" ]; then
        echo "ERROR: staging tree $dir does not exist -- the build that produces it failed." >&2
        exit 1
    fi

    # Bookkeeping that must never reach the repository. Releases stage clean,
    # but the snapshot path leaves maven-metadata-central-staging.xml behind,
    # and a local-repo copy would carry _remote.repositories. maven-metadata.xml
    # itself is owned by regen-maven-metadata.py, which derives it from the
    # bucket -- a per-build copy would list only the version just built and
    # would clobber the accumulated history.
    find "$dir" \( -name 'maven-metadata*.xml' \
                -o -name 'maven-metadata*.xml.*' \
                -o -name '_remote.repositories' \
                -o -name 'resolver-status.properties' \
                -o -name '.index' \) -delete

    if [ -z "$(find "$dir" -type f -print -quit)" ]; then
        echo "ERROR: staging tree $dir holds nothing to publish." >&2
        exit 1
    fi

    # Compare only the .sha1 sidecars, never the artifacts themselves. An object's
    # ETag equals its MD5 only for single-part uploads, and `aws s3 cp` switches to
    # multipart above 8MB -- so ETag-vs-MD5 on a jar would report every large
    # artifact as a conflict when a tag is retried. The sidecars are 40 bytes, so
    # always single-part, and each one uniquely identifies its artifact's content.
    echo "==> checking $dir for conflicting objects"
    # The version this run publishes (the release tag on CI), and whether it is
    # still unmarked. Only a confirmed 404 on the marker counts as unmarked.
    release_version="${R2_RELEASE_VERSION:-${GITHUB_REF_NAME:-}}"
    release_unmarked=0
    if [ -n "$release_version" ]; then
        marker_err=$(mktemp)
        if aws s3api head-object --bucket "$R2_BUCKET" \
                --key "maven2/com/codenameone/_cn1-releases/${release_version}/complete" \
                --endpoint-url "$ENDPOINT" >/dev/null 2>"$marker_err"; then
            :
        elif grep -qE '(404)|(Not Found)' "$marker_err"; then
            release_unmarked=1
        else
            echo "ERROR: could not determine whether release $release_version is marked complete." >&2
            cat "$marker_err" >&2
            rm -f "$marker_err"
            exit 1
        fi
        rm -f "$marker_err"
    fi
    conflicts=0
    head_err=$(mktemp)
    while IFS= read -r file; do
        key="maven2/${file#"$dir"/}"
        # Only a confirmed 404 means "not published yet". Throttling, auth and
        # transient endpoint errors must abort: treating them as absent would let
        # the copy below silently overwrite an immutable released artifact.
        if remote_etag=$(aws s3api head-object --bucket "$R2_BUCKET" --key "$key" \
                --endpoint-url "$ENDPOINT" --query ETag --output text 2>"$head_err"); then
            :
        elif grep -qE '(404)|(Not Found)' "$head_err"; then
            # The sidecar is absent, but an interrupted recursive copy can leave the
            # artifact behind without it. Say so loudly rather than silently treating
            # the whole coordinate as unpublished. A complete release always has both,
            # so artifact-without-sidecar means the previous upload never finished and
            # the version was never advertised in maven-metadata -- safe to finish.
            artifact_key="${key%.sha1}"
            if aws s3api head-object --bucket "$R2_BUCKET" --key "$artifact_key" \
                    --endpoint-url "$ENDPOINT" >/dev/null 2>&1; then
                echo "    NOTE: $artifact_key exists without its .sha1 -- completing an" \
                     "interrupted upload"
            fi
            continue
        else
            echo "ERROR: could not determine whether $key already exists." >&2
            cat "$head_err" >&2
            rm -f "$head_err"
            exit 1
        fi
        local_md5=$(md5 -q "$file" 2>/dev/null || md5sum "$file" | cut -d' ' -f1)
        if [ "${remote_etag//\"/}" != "$local_md5" ]; then
            # A version is immutable only once mark-release-complete.sh has marked
            # it; until then nothing advertises it, and a re-run of a failed release
            # rebuilds every jar with new timestamps, so every sidecar differs.
            # Refusing that re-run would leave a failed tag unrecoverable, so the
            # release's own version may be replaced while it is still unmarked.
            if [ -n "$release_version" ] && [ "$release_unmarked" = 1 ] \
                    && [[ "$key" == */"$release_version"/* ]]; then
                echo "    NOTE: replacing ${key%.sha1} from an earlier, unfinished attempt"
                continue
            fi
            echo "    CONFLICT: ${key%.sha1} already exists with different content"
            conflicts=$((conflicts + 1))
        fi
    done < <(find "$dir" -type f -name '*.sha1')
    rm -f "$head_err"

    if [ "$conflicts" -gt 0 ] && [ "${R2_ALLOW_OVERWRITE:-0}" != "1" ]; then
        echo "ERROR: $conflicts object(s) would be overwritten with different bytes." >&2
        echo "Released versions are immutable. Re-cut the release under a new version," >&2
        echo "or set R2_ALLOW_OVERWRITE=1 if you are deliberately replacing them." >&2
        exit 1
    fi

    # `cp --recursive`, never `sync`: sync --delete would erase every previous
    # version, because a staging tree only ever holds the release being built.
    # cp cannot delete, which is why it is used here.
    echo "==> uploading $dir"
    # R2 occasionally loses a part of a multipart upload and answers the final
    # CompleteMultipartUpload with InvalidPart (a release died on one
    # multipart jar this way). That is transient, so retry the copy. Re-copying the whole
    # tree is safe: the staged bytes are the same ones the conflict check above
    # vetted, and cp re-writes identical content.
    attempt=1
    until aws s3 cp "$dir" "s3://${R2_BUCKET}/maven2" --recursive \
            --endpoint-url "$ENDPOINT" \
            --cache-control "$IMMUTABLE" \
            --only-show-errors; do
        if [ "$attempt" -ge 3 ]; then
            echo "ERROR: upload of $dir failed after $attempt attempts." >&2
            exit 1
        fi
        echo "    upload attempt $attempt failed; retrying in $((attempt * 30))s" >&2
        sleep $((attempt * 30))
        attempt=$((attempt + 1))
    done
    n=$(find "$dir" -type f | wc -l | tr -d ' ')
    uploaded=$((uploaded + n))
    echo "    uploaded $n files"

done

# Uploading is not publishing: nothing here is discoverable until
# mark-release-complete.sh runs, once every upload for the tag has succeeded.
echo "==> done, $uploaded file(s) uploaded to s3://${R2_BUCKET}/maven2"
