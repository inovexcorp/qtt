# QTT measurements

Produced by `scripts/measure.py`; raw results in `results/`. Conditions: podman, QTT limited to 2 CPUs / 2 GB, PostgreSQL, Redis, mock Anzo (WireMock), 25 seeded routes, 10 cold starts; load from `scripts/tools/LoadGen.java` with 8 concurrent keep-alive clients for 30 s against an uncached route (every request calls the mock Anzo) and a cached route.

| Label | Commit | Image MB | Image gz MB | Layers | API ready ms (median, min-max) | First query ms (median) | RSS idle MB | RSS after load MB | Uncached rps / p50 / p95 ms | Cached rps / p50 / p95 ms | Note |
|---|---|---|---|---|---|---|---|---|---|---|---|
| phase0-karaf-baseline | 09a74fc+dirty | 684 | 400 | 12 | 12190 (12052-13871) | 12276 | 893.4 | 1043.0 | 1022 / 7.6 / 10.1 | 6312 / 1.0 / 1.9 | Karaf 4.4.1, openjdk:17.0.2-jdk, unmodified |
| phase1-karaf-jre-image | f52af70+dirty | 495 | 249 | 14 | 9350 (8556-10944) | 9418 | 818.8 | 824.4 | 1077 / 7.4 / 9.6 | 7318 / 0.9 / 1.6 | Temurin 17 JRE base, non-root, Monaco assets trimmed |
| phase2-karaf-trimmed-features | 144536b+dirty | 453 | 211 | 14 | 6218 (6043-6431) | 6284 | 673.7 | 759.1 | 1071 / 7.5 / 9.7 | 7341 / 0.9 / 1.6 | RDF4J subset bundle; no Elasticsearch/LMDB/MapDB/spatial, LangGraph4j, obr, jasypt, service-wrapper |
| phase5-quarkus-jvm-port | 7b4a1ea | 427 | 189 | 12 | 2540 (2423-2595) | 2630 | 452.1 | 569.2 | 1039 / 7.1 / 12.2 | 9002 / 0.8 / 1.3 | Camel Quarkus 3.40 JVM mode, Temurin 17 JRE; FreeMarker parse-once, Anzo client without streaming probe |
| phase7-quarkus-jvm-tuned | 97ae32d+dirty | 352 | 172 | 9 | 2114 (2100-2233) | 2193 | 295.8 | 347.8 | 1043 / 7.3 / 12.1 | 8808 / 0.8 / 1.4 | jlink Java 17 on Debian slim, AppCDS, SerialGC, unused LangChain4j jars excluded |
| security-fixes | 907f6d4+dirty | 353 | 173 | 9 | 2113 (2028-2122) | 2194 | 307.9 | 359.8 | 1044 / 7.3 / 12.0 | 8876 / 0.8 / 1.4 | Phase 7 image plus the password, disable and template-error fixes |
| baseline-netty-oidc | a900bb2+dirty | 357 | 176 | 9 | 2320 (2292-2322) | 2404 | 314.5 | 368.6 | 1058 / 7.4 / 11.6 | 8972 / 0.8 / 1.3 | netty-http 8888 (feature/oidc) |
| spike-platform-http | a900bb2+dirty | 358 | 176 | 9 | 2208 (2136-2340) | 2286 | 313.2 | 366.6 | 1281 / 6.2 / 8.3 | 8993 / 0.8 / 1.2 | platform-http /query on 8080 (plain) |
| java25-baseline-j17 | d2db78a+dirty | 355 | 172 | 9 | 2254 (2185-2325) | 2336 | 311.6 | 381.3 | 1131 / 7.0 / 9.9 | 8650 / 0.9 / 1.4 | jlink Java 17 + AppCDS (refactor/optimize d2db78a), rerun as baseline |
| java25-cds | d2db78a+dirty | 386 | 185 | 9 | 2158 (2056-2532) | 2231 | 316.4 | 452.1 | 1195 / 6.7 / 9.1 | 9097 / 0.8 / 1.3 | jlink Java 25 + AppCDS, SerialGC |
| java25-aot | d2db78a+dirty | 412 | 188 | 9 | 2468 (2200-2919) | 2578 | 328.0 | 514.9 | 1201 / 6.6 / 8.9 | 9450 / 0.8 / 1.2 | jlink Java 25 + AOT cache (JEP 483/514/515), SerialGC |
| java25-aot-coh | d2db78a+dirty | 420 | 188 | 9 | 2199 (2099-2233) | 2292 | 338.7 | 470.8 | 1237 / 6.5 / 8.6 | 9538 / 0.8 / 1.2 | jlink Java 25 + AOT cache + compact object headers, SerialGC |
| java25-final | d2db78a+dirty | 387 | 185 | 9 | 2203 (2066-2427) | 2284 | 316.8 | 434.6 | 1215 / 6.6 / 8.7 | 8654 / 0.9 / 1.3 | Dockerfile.jvm: jlink Java 25 + AppCDS, SerialGC |
