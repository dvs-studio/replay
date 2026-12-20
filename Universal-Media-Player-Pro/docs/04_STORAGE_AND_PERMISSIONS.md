# Storage, file browser and permissions

## Least privilege

Use:
1. SAF for user-selected folders and documents.
2. MediaStore for shared image/video/audio collections after the corresponding runtime permission is granted.
3. App-private storage for thumbnails, waveform peaks, transcode intermediates and the staged HTML server document root.

Do not request MANAGE_EXTERNAL_STORAGE by default. Do not use legacy WRITE_EXTERNAL_STORAGE. Do not scan arbitrary paths outside selected SAF roots and MediaStore collections.

## SAF

- ACTION_OPEN_DOCUMENT_TREE gives a user-selected folder.
- Persist only the URI and the read/write flags actually returned by the result intent using takePersistableUriPermission.
- Keep the tree URI, granted flags and user label. If grant is revoked, show a reselect action.
- Query children using DocumentsContract cursors and paging for large folders. DocumentFile is convenient for small immediate operations but its listFiles() materializes a child array; do not recurse entire large trees eagerly.
- Providers can be cloud-backed, slow, read-only or partially implemented.
- Use DocumentsContract flags/provider operations for rename, delete, copy, move and thumbnail capabilities.
- A content URI is not a filesystem path. Open through ContentResolver streams/file descriptors.

## Shared media runtime permissions

Request permissions only when user activates an indexed media collection:
- Android 13+: READ_MEDIA_IMAGES, READ_MEDIA_VIDEO and/or READ_MEDIA_AUDIO separately based on the feature.
- Android 14+: READ_MEDIA_VISUAL_USER_SELECTED and partial access handling for selected visual media.
- Android 12L and earlier: READ_EXTERNAL_STORAGE only as a capped legacy path, maxSdkVersion 32.
- One-off pickers can use Photo Picker or ACTION_OPEN_DOCUMENT without broad collection permission.
- SAF stays available when media permissions are denied.

## Network and local server

INTERNET is a normal permission needed for loopback TCP sockets. Bind httpd to 127.0.0.1 only. Do not request Wi-Fi, nearby-device or location permissions merely for localhost.

If the server persists while external browser is foreground, use a user-started foreground service with an explicit Stop notification and a valid Android 14+ foreground-service type/permission. specialUse requires the service-level subtype explanation and may need Play policy review. POST_NOTIFICATIONS is a runtime permission on Android 13+ for visible notifications.

## Proposed manifest inventory

Required baseline:
- INTERNET.

Contextual MediaStore:
- READ_EXTERNAL_STORAGE maxSdkVersion 32, only if using older MediaStore access.
- READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_AUDIO, only when those collection views are actually implemented.
- READ_MEDIA_VISUAL_USER_SELECTED on API34+ for partial photo/video access.

Optional active local server:
- FOREGROUND_SERVICE.
- FOREGROUND_SERVICE_SPECIAL_USE.
- POST_NOTIFICATIONS.

Do not add by default:
- MANAGE_EXTERNAL_STORAGE.
- WRITE_EXTERNAL_STORAGE.
- REQUEST_INSTALL_PACKAGES.
- QUERY_ALL_PACKAGES.
- Contacts, location, camera or microphone permissions.

Remove permissions for features not actually implemented. A file viewer/transcoder that only processes existing files does not need camera or microphone access.

## External app fallback

Use ACTION_VIEW with the original content URI and FLAG_GRANT_READ_URI_PERMISSION. Use resolver MIME type or maintained extension mapping. Catch ActivityNotFoundException. Do not create world-readable temporary files.

## File operations

- Same-provider copy/move/rename/delete should use provider-supported DocumentsContract operations.
- Cross-provider copy streams through a bounded buffer and shows progress/cancel.
- A Move action deletes source only after destination copy has completed and has been verified where practical.
- Hide or disable provider-unsupported operations.
- Never put file bytes in Room.
