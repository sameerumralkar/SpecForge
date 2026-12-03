package dev.specbuilder.changes;

import java.util.UUID;

/**
 * A request that four-eyes approval doesn't allow as asked (409): e.g. a direct edit of a live project. {@code code} tells
 * the page what to offer: LIVE_PROJECT (start a change), CHANGE_OPEN (one is already open), NOT_YOURS, SUBMITTED,
 * STALE (the live project changed underneath), NAME_TAKEN, OWN_CHANGE (a checker can't approve their own) or STATE.
 */
public class ChangeConflict extends RuntimeException {

    private final String code;
    private final UUID projectId;
    private final UUID changeId;

    public ChangeConflict(String code, String message, UUID projectId, UUID changeId) {
        super(message);
        this.code = code;
        this.projectId = projectId;
        this.changeId = changeId;
    }

    public String code() { return code; }
    public UUID projectId() { return projectId; }
    public UUID changeId() { return changeId; }
}
