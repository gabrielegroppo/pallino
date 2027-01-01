# Gives Databasus the images of notes to read: SFTP, read-only, as the API's own user (cloud/Dockerfile), and nothing else.
# restore-images.sh runs in it too.
FROM alpine:3.25@sha256:deacde40308b959536d03736c06b3d40e090189155a25fe244ec5c606cf9dc2e
RUN apk add --no-cache openssh-server \
    && adduser -D -u 10001 -s /bin/sh images && passwd -u -d images \
    && mkdir -m 700 /images && chown images:images /images
COPY sshd_config /etc/ssh/sshd_config
USER images
EXPOSE 2222
CMD ["/usr/sbin/sshd", "-D", "-e"]
