FROM node:24-bookworm-slim AS build
WORKDIR /app
COPY frontend/package*.json .
RUN npm ci --no-fund
COPY frontend/ .
RUN npm run build
FROM nginx:1.30.9-alpine3.24
RUN apk add --no-cache --upgrade 'busybox>=1.37.0-r35' 'busybox-binsh>=1.37.0-r35' 'ssl_client>=1.37.0-r35'
COPY ops/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 8080
