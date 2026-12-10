FROM node:24.20.0-bookworm-slim AS build
WORKDIR /workspace/frontend
RUN npm install --global pnpm@12.27.0
COPY frontend/package.json frontend/pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY frontend/ ./
RUN pnpm lint \
    && pnpm typecheck \
    && pnpm test \
    && pnpm build

FROM nginx:1.30.9-alpine3.24 AS runtime
COPY frontend/nginx/default.conf /etc/nginx/conf.d/default.conf
COPY --from=build /workspace/frontend/dist /usr/share/nginx/html
RUN nginx -t
EXPOSE 80
