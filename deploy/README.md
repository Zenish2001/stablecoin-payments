# Deploy (Track A, Zenish)

| Folder | Does | When |
| --- | --- | --- |
| `otel/` | OpenTelemetry collector config used by `docker-compose.yml` | Now |
| `postgres/` | Creates the risk, signer and chain databases next to payments on first start | Now |
| `helm/` | Umbrella chart; each service's own chart is written by its owner | Jan 18 to 24 |
| `terraform/` | One small AWS instance running k3s, with a billing alert; destroyed after the final demo | Jan 18 to 24 |

Locally, Kubernetes runs on kind. Images go to GitHub Container Registry from CI.
