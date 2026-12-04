FROM debian:trixie-slim

ENV TZ=Asia/Shanghai \
    NPM_CONFIG_REGISTRY=https://registry.npmmirror.com \
    CODELOOM_CHROME_BIN=/usr/bin/chromium \
    CODELOOM_CHROME_DRIVER=/usr/bin/chromedriver

# chromium 与 chromium-driver 同源同版本，避免运行时从 Google 下载驱动；
# fonts-noto-cjk 保证中文页面截图不乱码；npm 走国内镜像避免 300s 构建超时；
# apt 换腾讯云镜像，deb.debian.org 在国内经常卡在索引下载
RUN for f in /etc/apt/sources.list /etc/apt/sources.list.d/debian.sources; do \
      [ -f "$f" ] && sed -i 's|deb.debian.org|mirrors.cloud.tencent.com|g' "$f"; \
    done \
 && apt-get -o Acquire::Retries=3 update \
 && apt-get install -y --no-install-recommends \
      openjdk-21-jre-headless \
      chromium \
      chromium-driver \
      nodejs \
      npm \
      fonts-noto-cjk \
      ca-certificates \
      tzdata \
 && rm -rf /var/lib/apt/lists/*

WORKDIR /app

CMD ["java", "-Xms256m", "-Xmx512m", "-jar", "/app/app.jar"]
