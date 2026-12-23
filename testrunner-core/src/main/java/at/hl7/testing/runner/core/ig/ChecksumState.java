package at.hl7.testing.runner.core.ig;

/**
 * Whether the bytes of a package were checked against a checksum when it was resolved. The runner only warns about
 * a package that has none, so this is how a person sees it.
 */
public enum ChecksumState {

    /** Downloaded now, and its SHA-1 matched the one the registry lists. */
    VERIFIED,

    /** Downloaded now, but there was nothing to check it against: CI builds have no checksum, and a few old packages are listed without one. */
    ABSENT,

    /** Taken from the package cache; whatever put it there is trusted, it is not checked again. */
    NOT_CHECKED
}
