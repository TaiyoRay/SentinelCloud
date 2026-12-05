# SentinelX Cloud server. No npm dependencies: node:http + node:crypto + node:sqlite.
FROM node:22-alpine
WORKDIR /app
COPY server.mjs db.mjs cli.mjs ./
ENV NODE_ENV=production PORT=4700 DATA_DIR=/data NODE_NO_WARNINGS=1
USER node
EXPOSE 4700
HEALTHCHECK --interval=30s --timeout=5s --retries=3 CMD wget -qO- http://127.0.0.1:4700/api/v1/health >/dev/null || exit 1
CMD ["node", "server.mjs"]
