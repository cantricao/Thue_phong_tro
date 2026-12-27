# Google Maps Platform Backend Proxy

Zero-dependency Node.js (>= 20) HTTP proxy that keeps your server-side Google Maps Platform API key off the Android APK and forwards requests to **Routes API v2** and **Geocoding API v4**:

- `POST /api/routes` → `https://routes.googleapis.com/directions/v2:computeRoutes`
- `POST /api/route-matrix` → `https://routes.googleapis.com/distanceMatrix/v2:computeRouteMatrix`
- `POST /api/geocode` → `https://geocode.googleapis.com/v4/geocode/address/{encodedAddress}`
- `GET /healthz` → `{ "ok": true }`

## Setup

1. Enable **Routes API** and **Geocoding API** in the Google Cloud Console.
2. Create a server-side API key restricted by **server IP address** and limited strictly to **Routes API** and **Geocoding API** ([Add restrictions to API keys](https://docs.cloud.google.com/api-keys/docs/add-restrictions-api-keys)).
3. Run the proxy:

```bash
export GOOGLE_MAPS_SERVER_API_KEY="your_restricted_server_key"
export PORT=8080
npm start
```

4. Point the Android app to your deployed HTTPS proxy URL in `local.properties` (gitignored):

```properties
ROUTES_PROXY_BASE_URL=https://your-proxy.example.com
```

> **Privacy:** `server.mjs` does not log, store, or share user coordinates beyond forwarding requests to Google Maps Platform APIs. When deploying behind a reverse proxy or load balancer, ensure request-body logging is disabled so client coordinates are not retained in logs.
>
> **Note:** For production, deploy behind HTTPS, add client authentication / rate limiting, and verify compliance with the [Google Maps Platform Terms of Service](https://cloud.google.com/maps-platform/terms?utm_campaign=gmp_git_agentskills_v1) including [Prohibited Territories](https://cloud.google.com/maps-platform/terms/maps-prohibited-territories?utm_campaign=gmp_git_agentskills_v1).

## Test

```bash
npm test
```
