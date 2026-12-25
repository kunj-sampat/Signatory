# Lightweight Node 20 Alpine static + reverse-proxy frontend for Signatory
FROM node:20-alpine
WORKDIR /app
RUN addgroup -S signatory && adduser -S signatory -G signatory
COPY --chown=signatory:signatory . .
USER signatory

ENV FRONTEND_PORT=3000 \
    API_HOST=backend \
    API_PORT=8080

EXPOSE 3000

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD wget -qO- http://127.0.0.1:3000/ >/dev/null 2>&1 || exit 1

CMD ["node", "server.js"]
