package dev.specbuilder.intel.scan;

import java.util.List;
import java.util.Set;

/**
 * A pluggable, technology-specific extractor. The scan reads each file once, asks every scanner whether it
 * {@link #supports} it, lets it {@link #discover} (parse) it, then takes its objects, fields and relationships.
 * Scanners only parse: they never compile, load or run the repository's code.
 *
 * @param <P> what {@link #discover} produces (e.g. a Java syntax tree)
 */
public interface RepositoryScanner<P> {

    /** A short id, e.g. "java", stored with every artifact it read. */
    String id();

    /** The technologies whose definitions this scanner extracts. */
    Set<Technology> technologies();

    /** Constructs of its technologies it reads, for the list of what is supported. */
    List<String> extracts();

    boolean supports(SourceFile file);

    /** Parses the file. Throws {@link ScanException} when it can't (the file is reported, the scan goes on). */
    Discovery<P> discover(SourceFile file) throws ScanException;

    List<Extraction.ExtractedObject> extractObjects(Discovery<P> discovery);

    /** The fields of one of the objects {@link #extractObjects} returned (by default, those it carries). */
    default List<Extraction.ExtractedField> extractFields(Discovery<P> discovery, Extraction.ExtractedObject object) {
        return object.fields();
    }

    List<Extraction.ExtractedRelationship> extractRelationships(Discovery<P> discovery);

    /** A parsed file, with what the scanner saw but does not extract. */
    record Discovery<P>(SourceFile file, P parsed, List<Extraction.Unsupported> unsupported) {
    }

    class ScanException extends Exception {
        public ScanException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
