Apache HTTP Server runtime integration is not complete in this starter.

Do not copy an arbitrary desktop httpd binary into this folder. Build the pinned Apache httpd + APR + APR-util source for Android NDK, verify signatures and dependencies, then add ABI-specific native libraries through the dedicated UMP Pro workflow. The sample configuration is only a starting template and must be tested against the actual Android build.
