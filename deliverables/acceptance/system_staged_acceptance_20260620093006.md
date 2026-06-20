# System Staged Acceptance

- generatedAt: 20260620093006
- dockerConfig: /tmp/cloudclinic-docker-config
- gatewayPublicUrl: http://localhost:18080
- frontendPublicUrl: http://localhost:15173
- javaOpts: `-Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -Xss256k -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError`
- strictLive: 1

| Stage | Services | Script | Result | Report |
|-------|----------|--------|--------|--------|
- service not ready: api-gateway did not become reachable on port 18080
