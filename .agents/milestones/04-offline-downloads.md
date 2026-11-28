# Milestone 4: Offline Downloads

Status: shipped (without a paused state)

## Goal

Enable users to download audiobooks onto the device for offline listening with durable, resumable behavior.

## Main Work

- Define download entities and local file ownership.
- Introduce download state model: queued, downloading, completed, failed, removing (shipped without a paused state; cancelling removes unfinished tracks instead).
- Build durable background orchestration.
- Support cancellation, retry, and cleanup.
- Resolve playback source between remote and local media.
- Track storage usage and integrity.
- Decide partial download behavior and redownload strategy.

## Important Notes

- Download architecture must survive process death.
- Local media must be represented in the data layer explicitly.
- Download logic should not be hidden inside UI code or ad hoc services.

## Exit Criteria

- Users can download supported audiobook content.
- Offline playback works when network is unavailable.
- Download state survives app restarts.

## Shipped

- Books and chapters download as WorkManager work (one unique work per book), tracked per track in `track_downloads`. A partial file resumes with `If-Range`, and starts over when the server's ETag or Last-Modified no longer matches the stored one.
- A completed row whose file is missing, empty or unreadable, or whose track the server has since replaced (a different inode in the catalog's URL), counts as not downloaded: the repository reports it as failed to the screens, playback streams that track (and a retry after an error swaps in a file that finished meanwhile), and downloading again replaces the row.
- Downloaded tracks play from the device (`ResolveLocalTracksUseCase`), offline too.
- `DownloadStore.deleteAll` is bound to the real store and runs on logout and when someone else signs in.

## Dependencies

- Playback core must exist first.

## Risks

- Underestimating data-model changes required for track/file-level media.
- Treating downloads as a UI enhancement instead of a storage and sync subsystem.
