package com.rizkysiregar.narrativ.messaging.event;

/**
 * What happened to a post. {@link EngagementEvent#actorId()} says whose engagement it is, and means a little
 * different for each type:
 * <ul>
 *   <li>{@link #LIKED}, {@link #UNLIKED}: the user who liked or unliked.</li>
 *   <li>{@link #COMMENTED}, {@link #COMMENT_DELETED}: the author of the comment, also when somebody else (the post
 *       owner) deleted it, because it is that author's engagement that went away.</li>
 *   <li>{@link #REPORTED}: the reporter.</li>
 *   <li>{@link #REPORT_CLOSED}: the admin who resolved or dismissed the report.</li>
 * </ul>
 */
public enum EngagementType {
    LIKED,
    UNLIKED,
    COMMENTED,
    COMMENT_DELETED,
    REPORTED,
    REPORT_CLOSED
}
