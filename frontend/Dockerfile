# syntax=docker/dockerfile:1

# Node 22 LTS. Next 16 requires 20+; pinning the major keeps CI, the image and
# local development on the same runtime.
FROM node:22-alpine AS deps
WORKDIR /app

# package-lock.json alone decides this layer, so dependencies stay cached until
# the lockfile itself changes.
COPY package.json package-lock.json ./
RUN npm ci


FROM node:22-alpine AS build
WORKDIR /app
COPY --from=deps /app/node_modules ./node_modules
COPY . .

ENV NEXT_TELEMETRY_DISABLED=1
RUN npm run build


FROM node:22-alpine AS runtime
WORKDIR /app

ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=3000 \
    HOSTNAME=0.0.0.0

# next.config.ts sets output:"standalone", so .next/standalone already contains
# server.js plus only the traced dependencies. static/ and public/ are not
# traced and have to be copied alongside it.
COPY --from=build /app/.next/standalone ./
COPY --from=build /app/.next/static ./.next/static
COPY --from=build /app/public ./public

# node:alpine ships an unprivileged `node` user; no need to create one.
USER node

EXPOSE 3000

# src/app/api/[...path]/route.ts reads BACKEND_URL while the server runs, so one image fits any backend, e.g.
#   docker run -e BACKEND_URL=http://backend:8081 ...
CMD ["node", "server.js"]
