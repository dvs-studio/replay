# Dedicated GitHub Actions and temporary signing

## Isolation

The dedicated workflow is .github/workflows/build-ump-pro-android.yml. Trigger only:
- push to main when Universal-Media-Player-Pro/** or the workflow changes;
- manual workflow_dispatch.

Do not edit Replay's existing Android/vendor workflows.

## Pipeline

1. Checkout repository.
2. Install JDK17, Android SDK platform37, build-tools36.0.0, NDK30.0.16248370 and CMake3.22.1.
3. Validate Gradle, Kotlin, manifest and native CMake.
4. Run unit tests, lint and Android resource validation.
5. Build debug and release APK.
6. Generate a temporary one-run signing key on the runner.
7. zipalign, sign release APK and verify certificate/signature.
8. Generate SHA256 sums, signing certificate fingerprint and build metadata.
9. Upload debug APK, randomly signed release APK and checksum/fingerprint files.

## Temporary random certificate

- Generate a random RSA keypair and random password during each run.
- Never commit a keystore/private key; never put the one-run password in Actions secrets.
- Do not echo secret values.
- Keep keystore only in runner temp storage; delete it in final cleanup.
- Artifact name: Universal-Media-Player-Pro-random-signed.
- Include SHA256SUMS.txt and signing-certificate-fingerprint.txt.
- Every run has a different identity. New APK cannot update an older random-signed install; uninstall old build first.
- Future Play distribution needs a separate stable, user-controlled Play App Signing flow.

## Testing

A CI APK proves build/sign compilation only, not physical media/SAF/GLES/Apache runtime. Add device test plan separately.
