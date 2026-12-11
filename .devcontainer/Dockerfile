FROM mcr.microsoft.com/devcontainers/java:1-17-bookworm

USER root
RUN rm -f /etc/apt/sources.list.d/yarn.list /etc/apt/sources.list.d/yarn.sources \
    && apt-get update \
    && apt-get install -y --no-install-recommends \
       curl wget unzip zip python3 ca-certificates git \
       libglu1-mesa libpulse0 libx11-6 libx11-xcb1 libxcb1 \
       libxcb-cursor0 libxcb-xinerama0 libxcb-xkb1 libxcomposite1 \
       libxcursor1 libxi6 libxrandr2 libxtst6 libnss3 libasound2 \
       libgbm1 libdrm2 libxdamage1 libxfixes3 libxrender1 \
       libxkbcommon0 libxshmfence1 \
    && rm -rf /var/lib/apt/lists/*

ENV ANDROID_HOME=/opt/android-sdk
ENV ANDROID_SDK_ROOT=/opt/android-sdk
ENV GRADLE_HOME=/opt/gradle/gradle-9.6.0
ENV PATH=${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools:${ANDROID_HOME}/emulator:${GRADLE_HOME}/bin:${PATH}

RUN mkdir -p /opt/android-sdk /opt/gradle \
    && chown -R vscode:vscode /opt/android-sdk /opt/gradle
