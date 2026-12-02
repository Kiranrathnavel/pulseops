# syntax=docker/dockerfile:1.7
FROM node:22-alpine AS deps
WORKDIR /app
COPY ops-console/package.json ops-console/package-lock.json ./
RUN npm ci

FROM node:22-alpine AS builder
WORKDIR /app
COPY --from=deps /app/node_modules ./node_modules
COPY ops-console/ ./
ENV NEXT_TELEMETRY_DISABLED=1
RUN npm run build

FROM node:22-alpine AS runner
WORKDIR /app
ENV NODE_ENV=production
ENV NEXT_TELEMETRY_DISABLED=1
ENV PORT=3000
ENV HOSTNAME=0.0.0.0

RUN addgroup -S pulseops && adduser -S pulseops -G pulseops
COPY --from=builder /app/public ./public
COPY --from=builder --chown=pulseops:pulseops /app/.next/standalone ./
COPY --from=builder --chown=pulseops:pulseops /app/.next/static ./.next/static

USER pulseops
EXPOSE 3000
CMD ["node", "server.js"]
