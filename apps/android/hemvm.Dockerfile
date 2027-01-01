FROM eclipse-temurin:17-jdk-noble

SHELL ["/bin/bash", "-euo", "pipefail", "-c"]

# Native linux/arm64 builder image for Apple Silicon HemVM guests (no QEMU emulation).
# - Base: Ubuntu 24.04 (noble, glibc 2.39) required by Commit451's 36.1.0 ARM64 build-tools.
# - Build Tools: Google's Java tools (d8, apksigner) + Commit451's SHA-256-pinned ARM64 native binaries.
# - NDK: Google official android-ndk-r31-beta1-linux-arm64.zip (SHA-1 pinned from repository2-3.xml),
#   with unused target ABIs stripped to keep the image compact and a linux-x86_64 symlink so
#   Blood 0.0.29's NDK discovery finds it automatically.
# - Blood 0.0.29 (official linux-arm64 release) and Kotlin 2.2.21 (pure JVM).
ENV ANDROID_HOME=/opt/android-sdk-linux \
    ANDROID_SDK_ROOT=/opt/android-sdk-linux \
    ANDROID_BUILD_TOOLS_VERSION=36.1.0 \
    ANDROID_NDK_VERSION=31.0.15709815 \
    ANDROID_NDK_HOME=/opt/android-sdk-linux/ndk/31.0.15709815 \
    ACTWIRE_TOOLCHAIN_CACHE=/opt/actwire-tools \
    BLOOD=/opt/actwire-tools/blood-0.0.29/blood \
    KOTLIN_HOME=/opt/actwire-tools/kotlin-2.2.21/kotlinc \
    PATH="${PATH}:/opt/android-sdk-linux/cmdline-tools/latest/bin:/opt/android-sdk-linux/platform-tools"

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        clang curl git python3 unzip xz-utils zip \
    && rm -rf /var/lib/apt/lists/* \
    && ln -sf /usr/bin/clang /usr/local/bin/cc \
    && git --version >/dev/null && python3 --version >/dev/null \
    && clang --version >/dev/null && cc --version >/dev/null \
    && unzip -v >/dev/null && zip -v >/dev/null && curl --version >/dev/null

# Android SDK command-line tools (pure JVM) + pinned platform + build-tools
COPY toolchain.env /opt/actwire/
RUN source /opt/actwire/toolchain.env \
    && mkdir -p "$ANDROID_HOME/cmdline-tools" \
    && curl -fsSL --retry 3 https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip -o /tmp/cmdline-tools.zip \
    && unzip -q /tmp/cmdline-tools.zip -d "$ANDROID_HOME/cmdline-tools" \
    && mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest" \
    && rm /tmp/cmdline-tools.zip \
    && (yes | sdkmanager --sdk_root="$ANDROID_HOME" --licenses >/dev/null || true) \
    && sdkmanager --sdk_root="$ANDROID_HOME" --install "platforms;android-$ACTWIRE_ANDROID_PLATFORM" "build-tools;$ACTWIRE_ANDROID_BUILD_TOOLS"

# Replace the four x86_64 native build-tools binaries with Commit451 ARM64 builds (SHA-256 pinned)
RUN bt="$ANDROID_HOME/build-tools/$ANDROID_BUILD_TOOLS_VERSION" \
    && base="https://github.com/Commit451/android-arm-build-tools/releases/download/platform-tools-36.1.0" \
    && curl -fsSL --retry 3 "$base/aapt2" -o "$bt/aapt2" \
    && curl -fsSL --retry 3 "$base/aidl" -o "$bt/aidl" \
    && curl -fsSL --retry 3 "$base/zipalign" -o "$bt/zipalign" \
    && curl -fsSL --retry 3 "$base/split-select" -o "$bt/split-select" \
    && (cd "$bt" && printf '%s\n' \
        '4c26df03aaffd2878b5e57390b6a7b889583e804cfa62b35c3ed179ba6d5954a  aapt2' \
        'ce85d4284d8169010c62ff0abf5dddcd15eccdbdf3e3600e9faf92d4f212d440  aidl' \
        '3a3a5417db4c0d0851dedfa051ff725988f9e282972d02a8adb40b6f253e4b93  zipalign' \
        'a9ea899cb6548a342051582a1a44e821cad10d19125cdb385b6da5e93d1c988b  split-select' \
        | sha256sum -c -) \
    && chmod 755 "$bt/aapt2" "$bt/aidl" "$bt/zipalign" "$bt/split-select" \
    && "$bt/aapt2" version

# Official Google Android NDK r31-beta1 with native linux-arm64 host toolchain.
# Strip unused target sysroot ABIs (Actwire ships arm64-v8a only) to save ~1 GB.
RUN curl -fsSL --retry 3 https://dl.google.com/android/repository/android-ndk-r31-beta1-linux-arm64.zip -o /tmp/ndk.zip \
    && echo 'be1d2d5505fcee614bb81e43b77abf06b8751be3  /tmp/ndk.zip' | sha1sum -c - \
    && mkdir -p "$ANDROID_HOME/ndk" \
    && unzip -q /tmp/ndk.zip -d "$ANDROID_HOME/ndk" \
    && rm /tmp/ndk.zip \
    && mv "$ANDROID_HOME/ndk/android-ndk-r31-beta1" "$ANDROID_NDK_HOME" \
    && sysroot="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-arm64/sysroot/usr/lib" \
    && rm -rf "$sysroot/riscv64-linux-android" "$sysroot/i686-linux-android" "$sysroot/x86_64-linux-android" "$sysroot/arm-linux-androideabi" \
    && ln -sfn linux-arm64 "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64" \
    && "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-arm64/bin/aarch64-linux-android28-clang" --version | head -n1

# Pinned Blood 0.0.29 (official linux-arm64) + Kotlin 2.2.21 (pure JVM)
RUN source /opt/actwire/toolchain.env \
    && mkdir -p "$ACTWIRE_TOOLCHAIN_CACHE/blood-$ACTWIRE_BLOOD_VERSION" "$ACTWIRE_TOOLCHAIN_CACHE/kotlin-$ACTWIRE_KOTLIN_VERSION" \
    && curl -fsSL --retry 3 "https://github.com/anomalyco/blood/releases/download/v$ACTWIRE_BLOOD_VERSION/blood-$ACTWIRE_BLOOD_VERSION-linux-arm64.tar.gz" -o /tmp/blood.tar.gz \
    && echo '7d89c373b932ae318c022644e7101fa9a2cd792ff293e76012c19abcc5b51025  /tmp/blood.tar.gz' | sha256sum -c - \
    && tar -xzf /tmp/blood.tar.gz -C "$ACTWIRE_TOOLCHAIN_CACHE/blood-$ACTWIRE_BLOOD_VERSION" \
    && rm /tmp/blood.tar.gz \
    && "$BLOOD" --version \
    && curl -fsSL --retry 3 "https://github.com/JetBrains/kotlin/releases/download/v$ACTWIRE_KOTLIN_VERSION/kotlin-compiler-$ACTWIRE_KOTLIN_VERSION.zip" -o /tmp/kotlin.zip \
    && echo 'a623871f1cd9c938946948b70ef9170879f0758043885bbd30c32f024e511714  /tmp/kotlin.zip' | sha256sum -c - \
    && unzip -q /tmp/kotlin.zip -d "$ACTWIRE_TOOLCHAIN_CACHE/kotlin-$ACTWIRE_KOTLIN_VERSION" \
    && rm /tmp/kotlin.zip \
    && "$KOTLIN_HOME/bin/kotlinc" -version 2>&1
