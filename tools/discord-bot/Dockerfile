FROM python:3.12-slim AS cli
ARG TARGETARCH
RUN apt-get update && apt-get install -y --no-install-recommends curl ca-certificates \
    && case "$TARGETARCH" in \
        amd64) sha=a476449fa9625413c54a3734eded62e9e480e49f421ff08e7f3b3879c059a033 ;; \
        arm64) sha=5e8a0c51e1a8345f36bd0b8bb88604b6a5388df16f3ab3e3b9b6d794fa223a67 ;; \
        *) exit 1 ;; \
    esac \
    && asset="gh_2.106.0_linux_${TARGETARCH}" \
    && curl -fsSL "https://github.com/cli/cli/releases/download/v2.106.0/${asset}.tar.gz" -o /tmp/gh.tar.gz \
    && echo "$sha  /tmp/gh.tar.gz" | sha256sum --check \
    && tar -xzf /tmp/gh.tar.gz -C /tmp "${asset}/bin/gh" \
    && mv "/tmp/${asset}/bin/gh" /usr/local/bin/gh

FROM python:3.12-slim
COPY --from=cli /usr/local/bin/gh /usr/local/bin/gh
ENV PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt && useradd --uid 10001 --create-home bot && mkdir /data && chown bot /data
COPY bot ./bot
USER bot
VOLUME /data
CMD ["python", "-m", "bot.main"]
