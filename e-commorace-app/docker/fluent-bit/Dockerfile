# Fluent Bit built from GitHub release — avoids Docker Hub pull failures for fluent/fluent-bit:3.2
FROM alpine:3.19

ARG FLB_VERSION=3.2.4
ARG TARGETARCH=amd64

RUN apk add --no-cache ca-certificates tini curl \
    && curl -fsSL "https://github.com/fluent/fluent-bit/releases/download/v${FLB_VERSION}/fluent-bit-${FLB_VERSION}-linux-x86_64.tar.gz" \
       -o /tmp/flb.tgz \
    && mkdir -p /opt/fluent-bit \
    && tar -xzf /tmp/flb.tgz -C /opt/fluent-bit --strip-components=1 \
    && rm /tmp/flb.tgz \
    && apk del curl

COPY fluent-bit.conf /fluent-bit/etc/fluent-bit.conf
COPY parsers.conf /fluent-bit/etc/parsers.conf

ENV SPLUNK_HEC_TOKEN=ecommerce-hec-dev-change-in-prod

ENTRYPOINT ["/usr/bin/tini", "--"]
CMD ["/opt/fluent-bit/bin/fluent-bit", "-c", "/fluent-bit/etc/fluent-bit.conf"]
