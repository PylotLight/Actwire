#!/usr/bin/env bash
# Run locally, from the owner's authenticated gh session. Never commit the key.
set -euo pipefail
set +x
umask 077
ROOT=$(cd "$(dirname "$0")/.." && pwd)
REPO=PylotLight/Actwire
CANONICAL=$(cat "$ROOT/apps/android/release-cert.sha256")
ENVIRONMENT=android-release
for cmd in gh keytool base64; do
    command -v "$cmd" >/dev/null || { echo "Install $cmd first." >&2; exit 2; }
done
gh auth status >/dev/null
case "${1:-}" in
    --reuse-debug)
        [[ $# == 1 ]] || { echo 'Usage: setup-android-release.sh [--reuse-debug]' >&2; exit 2; }
        KEY="$ROOT/apps/android/build/actwire-debug.jks"
        ALIAS=actwire-dev
        [[ -f "$KEY" ]] || { echo "Existing local dev key not found: $KEY" >&2; exit 2; }
        # Only this specific pre-existing local key uses the historical dev password.
        export ACTWIRE_RELEASE_STORE_PASSWORD=android ACTWIRE_RELEASE_KEY_PASSWORD=android
        ;;
    '')
        KEY=${ACTWIRE_RELEASE_KEYSTORE:-"$HOME/.actwire/signing/actwire-release.p12"}
        ALIAS=${ACTWIRE_RELEASE_KEY_ALIAS:-actwire-release}
        ;;
    *) echo 'Usage: setup-android-release.sh [--reuse-debug]' >&2; exit 2 ;;
esac
# Fail if the repo variable query is not authorized; do not overwrite an existing identity blindly.
CURRENT=$(gh variable list --repo "$REPO" --json name,value --jq '.[] | select(.name == "ANDROID_RELEASE_CERT_SHA256") | .value')
if [[ -n "$CURRENT" && "$CURRENT" != "$CANONICAL" ]]; then
    echo 'Repository fingerprint differs from the canonical Android identity; refusing to replace it.' >&2
    exit 2
fi
if [[ ! -f "$KEY" ]]; then
    echo 'Canonical signing key is required. Restore the existing private key; do not generate a replacement.' >&2
    exit 2
fi
if [[ "${1:-}" != --reuse-debug ]]; then
    if [[ -n "${ACTWIRE_RELEASE_PASSWORD_FILE:-}" ]]; then
        [[ -f "$ACTWIRE_RELEASE_PASSWORD_FILE" ]] || { echo 'Private password file not found.' >&2; exit 2; }
        ACTWIRE_RELEASE_STORE_PASSWORD=$(cat "$ACTWIRE_RELEASE_PASSWORD_FILE")
        ACTWIRE_RELEASE_KEY_PASSWORD="$ACTWIRE_RELEASE_STORE_PASSWORD"
    else
        read -r -s -p "Keystore password: " ACTWIRE_RELEASE_STORE_PASSWORD; printf '\n'
        read -r -s -p "Key password (Enter if same): " ACTWIRE_RELEASE_KEY_PASSWORD; printf '\n'
        ACTWIRE_RELEASE_KEY_PASSWORD=${ACTWIRE_RELEASE_KEY_PASSWORD:-$ACTWIRE_RELEASE_STORE_PASSWORD}
    fi
    export ACTWIRE_RELEASE_STORE_PASSWORD ACTWIRE_RELEASE_KEY_PASSWORD
fi
# Hash the public signing certificate's DER bytes, not the private keystore.
if command -v sha256sum >/dev/null; then
    CERT=$(keytool -exportcert -keystore "$KEY" -alias "$ALIAS" -storepass:env ACTWIRE_RELEASE_STORE_PASSWORD | sha256sum | awk '{print $1}')
else
    CERT=$(keytool -exportcert -keystore "$KEY" -alias "$ALIAS" -storepass:env ACTWIRE_RELEASE_STORE_PASSWORD | shasum -a 256 | awk '{print $1}')
fi
[[ "$CERT" =~ ^[0-9a-f]{64}$ ]] || { echo 'Could not read signing certificate.' >&2; exit 2; }
if [[ "$CERT" != "$CANONICAL" ]]; then
    echo 'Certificate differs from canonical Android signing identity. Nothing uploaded.' >&2
    exit 2
fi
# All secrets flow on stdin; no credentials or key bytes are printed or passed as command-line args.
echo "Signing certificate SHA-256: $CERT"
echo "Repository: $REPO"
echo "Keep an encrypted backup of the keystore and passwords; update installs require this same key."
read -r -p "Configure the main-only release environment and store its signing secrets? [y/N] " APPROVE
[[ "$APPROVE" == y || "$APPROVE" == Y ]] || { echo 'No GitHub secrets changed.'; exit 0; }
# Release environment scopes secrets to main, even if someone edits a different branch workflow.
existing=$(gh api "repos/$REPO/environments" --paginate --jq '.environments[] | select(.name == "android-release") | .name')
configure=false
if [[ -z "$existing" ]]; then
    configure=true
else
    current_policy=$(gh api "repos/$REPO/environments/$ENVIRONMENT" --jq '.deployment_branch_policy')
    if [[ "$current_policy" == null ]]; then
        rules=$(gh api "repos/$REPO/environments/$ENVIRONMENT" --jq '.protection_rules | length')
        [[ "$rules" == 0 ]] || { echo 'Existing environment has other protection rules; configure main-only manually.' >&2; exit 2; }
        configure=true
    else
        valid_policy=$(gh api "repos/$REPO/environments/$ENVIRONMENT" --jq '.deployment_branch_policy.custom_branch_policies == true and .deployment_branch_policy.protected_branches == false')
        [[ "$valid_policy" == true ]] || { echo 'Existing release environment has a different branch policy; review it manually.' >&2; exit 2; }
    fi
fi
if [[ "$configure" == true ]]; then
    printf '%s' '{"deployment_branch_policy":{"protected_branches":false,"custom_branch_policies":true}}' |
        gh api --method PUT "repos/$REPO/environments/$ENVIRONMENT" --input - >/dev/null
fi
policies=$(gh api "repos/$REPO/environments/$ENVIRONMENT/deployment-branch-policies" --paginate --jq '.branch_policies[] | [.type,.name] | @tsv')
if [[ -z "$policies" ]]; then
    printf '%s' '{"name":"main","type":"branch"}' |
        gh api --method POST "repos/$REPO/environments/$ENVIRONMENT/deployment-branch-policies" --input - >/dev/null
fi
policies=$(gh api "repos/$REPO/environments/$ENVIRONMENT/deployment-branch-policies" --paginate --jq '.branch_policies[] | [.type,.name] | @tsv')
[[ "$policies" == $'branch\tmain' ]] || {
    echo 'Release environment must permit exactly the main branch; no signing secrets uploaded.' >&2
    exit 2
}
base64 < "$KEY" | gh secret set ANDROID_RELEASE_KEYSTORE_B64 --repo "$REPO" --env "$ENVIRONMENT"
printf '%s' "$ALIAS" | gh secret set ANDROID_RELEASE_KEY_ALIAS --repo "$REPO" --env "$ENVIRONMENT"
printf '%s' "$ACTWIRE_RELEASE_STORE_PASSWORD" | gh secret set ANDROID_RELEASE_STORE_PASSWORD --repo "$REPO" --env "$ENVIRONMENT"
printf '%s' "$ACTWIRE_RELEASE_KEY_PASSWORD" | gh secret set ANDROID_RELEASE_KEY_PASSWORD --repo "$REPO" --env "$ENVIRONMENT"
gh variable set ANDROID_RELEASE_CERT_SHA256 --repo "$REPO" --body "$CERT"
unset ACTWIRE_RELEASE_STORE_PASSWORD ACTWIRE_RELEASE_KEY_PASSWORD
echo 'Signing setup complete. Run the manual Android APK workflow.'
