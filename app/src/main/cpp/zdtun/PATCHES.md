# Local changes to the vendored zdtun

Upstream: https://github.com/emanuele-f/zdtun (LGPL-3.0-or-later, see `COPYING`)
Vendored commit: `8b40cd67d15f363c46d22cfc9b751cf743e1d48c`

Only `zdtun.c` was changed. The change wraps these constants in `#ifndef`
so the build system can override them (see `../CMakeLists.txt`):

- `MAX_NUM_SOCKETS`, `NUM_SOCKETS_AFTER_PURGE`
- `TCP_TIMEOUT_SEC`, `UDP_TIMEOUT_SEC`, `ICMP_TIMEOUT_SEC`

Why: the upstream defaults (128 sockets, 60 s idle TCP timeout) suit a packet
capture tool, but not a VPN that carries the traffic of a whole phone.
Long-lived idle connections (push channels of messengers) would be dropped
after 60 s, and more than 128 parallel sockets makes zdtun evict the oldest
connections.

```diff
@@ -35,9 +35,15 @@
+#ifndef ICMP_TIMEOUT_SEC
 #define ICMP_TIMEOUT_SEC 5
+#endif
+#ifndef UDP_TIMEOUT_SEC
 #define UDP_TIMEOUT_SEC 30
+#endif
+#ifndef TCP_TIMEOUT_SEC
 #define TCP_TIMEOUT_SEC 60
+#endif
@@ -46,8 +52,12 @@
+  #ifndef MAX_NUM_SOCKETS
   #define MAX_NUM_SOCKETS 128
+  #endif
+  #ifndef NUM_SOCKETS_AFTER_PURGE
   #define NUM_SOCKETS_AFTER_PURGE 96
+  #endif
```
