FROM node:24.23.0-alpine3.25 AS build
WORKDIR /workspace/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM caddy:2.11.9-alpine
COPY infrastructure/deployment/Caddyfile /etc/caddy/Caddyfile
COPY --from=build /workspace/frontend/dist /srv
EXPOSE 80 443
