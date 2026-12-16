package dev.specbuilder.intel.scan;

/** A data type in technology-neutral terms, so fields from different languages can be compared. */
public enum NormalizedType {
    STRING, INTEGER, LONG, DECIMAL, NUMBER, BOOLEAN, DATE, DATE_TIME, TIME, UUID, BINARY, ENUM, OBJECT, ARRAY, MAP, UNKNOWN
}
