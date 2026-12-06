# Extra comic issues for the tablet

Drop an issue here as `<id>.json` and the tablet fetches it the next time it finds the laptop
(`server/comics.js`). A file here replaces the APK copy with the same id. Validate first:
`tools/comicart/run.sh validate server/comics/<id>.json`. Format: COMICS.md.
