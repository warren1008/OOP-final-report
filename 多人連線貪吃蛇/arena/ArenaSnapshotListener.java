package arena;

/** Shared Observer contract; null frame clears the current session. Always called on EDT. */
interface ArenaSnapshotListener {
    void onSnapshot(FrameState frame, int myId);
}
