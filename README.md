# Shadow Browser

A Chrome-like Android browser with a built-in downloader.

- Tabs, incognito tabs, bookmarks, history, find in page, desktop site, full-screen video.
- **Downloader** (Settings > Downloader): a download button appears on every page.
  - Saves videos and images found on the page.
  - YouTube, Instagram, TikTok and 1000+ other sites through yt-dlp (updatable inside the app).
  - Torrent and magnet links.
- Every download can be paused and **continues where it stopped** (HTTP range resume, yt-dlp part files,
  torrent re-check). It waits for the network and retries by itself.
- Save to a folder on this phone **or on a phone paired in Shadow Explorer**.
- Updates itself from Settings, and is listed in ElenaInstaller.

## Build

GitHub Actions builds a signed APK on every push to `main` and publishes it as a release:

https://github.com/shadowakira88-lgtm/elenabrowser/releases/latest/download/ElenaBrowser.apk
