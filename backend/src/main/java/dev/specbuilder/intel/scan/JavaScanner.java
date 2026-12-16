package dev.specbuilder.intel.scan;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.*;
import com.github.javaparser.ast.expr.*;
import com.github.javaparser.ast.nodeTypes.NodeWithJavadoc;
import com.github.javaparser.ast.type.ArrayType;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.PrimitiveType;
import com.github.javaparser.ast.type.Type;
import dev.specbuilder.intel.scan.Extraction.*;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Java source: classes, records and enums that carry data (DTOs, request and response bodies, JPA entities and
 * embeddables, value objects, events). The file is parsed into a syntax tree; nothing is compiled, loaded or run.
 * <p>
 * Whether a class carries data is decided from what the source states: a record or enum always does; a class does when
 * it is a JPA entity, or uses data annotations (Lombok, Jackson, Bean Validation, OpenAPI, JAXB), or is named or
 * packaged like one (…Dto, …Request, a "dto" or "model" package). Services, controllers, configuration, repositories,
 * interfaces and classes without instance fields are skipped; the reason is kept with each object.
 */
@Component
public class JavaScanner implements RepositoryScanner<CompilationUnit> {

    private static final Set<String> NOT_DATA = Set.of("Service", "Component", "Controller", "RestController", "Configuration",
            "Repository", "SpringBootApplication", "ControllerAdvice", "RestControllerAdvice", "Mapper", "FeignClient",
            "AutoConfiguration", "ConfigurationProperties", "Aspect", "WebFilter", "EnableWebSecurity", "Endpoint");
    private static final Set<String> DATA_ANNOTATIONS = Set.of("Entity", "Embeddable", "MappedSuperclass", "Table", "Document",
            "Data", "Value", "Getter", "Setter", "Builder", "SuperBuilder", "AllArgsConstructor", "NoArgsConstructor",
            "RequiredArgsConstructor", "JsonInclude", "JsonIgnoreProperties", "JsonTypeInfo", "Schema", "XmlRootElement",
            "XmlType", "XmlAccessorType", "Immutable", "Embedded", "Introspected", "Serdeable");
    private static final Set<String> FIELD_DATA_ANNOTATIONS = Set.of("JsonProperty", "JsonFormat", "JsonIgnore", "JsonAlias",
            "SerializedName", "Column", "Id", "NotNull", "NotBlank", "NotEmpty", "Size", "Pattern", "Min", "Max", "DecimalMin",
            "DecimalMax", "Digits", "Email", "Schema", "JoinColumn", "ManyToOne", "OneToMany", "OneToOne", "ManyToMany",
            "Enumerated", "XmlElement", "XmlAttribute", "Positive", "PositiveOrZero", "Negative", "NegativeOrZero", "Past",
            "PastOrPresent", "Future", "FutureOrPresent", "Valid");
    private static final List<String> DATA_SUFFIXES = List.of("Dto", "DTO", "Request", "Response", "Model", "Entity", "VO", "Vo",
            "Event", "Message", "Payload", "Resource", "Record", "Details", "Detail", "Info", "Data", "Summary", "View", "Command");
    private static final Set<String> DATA_PACKAGES = Set.of("dto", "dtos", "model", "models", "domain", "entity", "entities", "payload",
            "payloads", "request", "requests", "response", "responses", "vo", "event", "events", "message", "messages", "schema",
            "schemas", "resource", "resources", "bean", "beans", "pojo", "data");
    private static final Set<String> COLLECTIONS = Set.of("List", "Set", "Collection", "Iterable", "SortedSet", "LinkedList",
            "ArrayList", "HashSet", "LinkedHashSet", "TreeSet", "Queue", "Deque", "Stream", "Flux");
    private static final Set<String> MAPS = Set.of("Map", "HashMap", "LinkedHashMap", "TreeMap", "SortedMap", "ConcurrentHashMap");

    private final JavaParser parser = new JavaParser(new ParserConfiguration()
            .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21).setAttributeComments(true));

    @Override
    public String id() {
        return "java";
    }

    @Override
    public Set<Technology> technologies() {
        return EnumSet.of(Technology.JAVA, Technology.SPRING_BOOT);
    }

    @Override
    public List<String> extracts() {
        return List.of("classes, records and enums that carry data (DTOs, JPA entities and embeddables, value objects)",
                "fields and record components: type, Jackson names, Bean Validation, JPA @Column, OpenAPI @Schema, Javadoc",
                "inheritance, composition, collections, maps, JPA associations and nested types");
    }

    @Override
    public boolean supports(SourceFile file) {
        return file.extension().equals("java") && !file.fileName().equals("module-info.java")
                && !file.fileName().equals("package-info.java");
    }

    @Override
    public Discovery<CompilationUnit> discover(SourceFile file) throws ScanException {
        ParseResult<CompilationUnit> r = parser.parse(file.content());
        if (r.getResult().isEmpty() || !r.isSuccessful()) {
            String problem = r.getProblems().isEmpty() ? "unreadable" : r.getProblems().getFirst().getVerboseMessage();
            throw new ScanException("Java syntax could not be read: " + problem.lines().findFirst().orElse(problem), null);
        }
        return new Discovery<>(file, r.getResult().get(), new ArrayList<>());
    }

    @Override
    public List<ExtractedObject> extractObjects(Discovery<CompilationUnit> d) {
        String pkg = d.parsed().getPackageDeclaration().map(p -> p.getNameAsString()).orElse("");
        List<ExtractedObject> out = new ArrayList<>();
        for (TypeDeclaration<?> t : d.parsed().getTypes()) collect(d, t, pkg, null, out);
        return out;
    }

    @Override
    public List<ExtractedRelationship> extractRelationships(Discovery<CompilationUnit> d) {
        List<ExtractedRelationship> out = new ArrayList<>();
        for (ExtractedObject o : extractObjects(d)) {
            if (o.parentName() != null) out.add(new ExtractedRelationship(o.key(), o.parentName(), null, "INHERITS", null));
            if (o.enclosingName() != null) out.add(new ExtractedRelationship(o.key(), o.enclosingName(), null, "NESTED_IN", null));
            for (ExtractedField f : o.fields()) {
                if (f.refTypeName() == null) continue;
                String jpa = jpaAssociation(f.annotations());
                if (jpa != null) {
                    out.add(new ExtractedRelationship(o.key(), f.refTypeName(), f.name(), "REFERENCES",
                            jpa.equals("OneToMany") || jpa.equals("ManyToMany") ? "*" : "1"));
                } else if (f.normalizedType() == NormalizedType.ARRAY) {
                    out.add(new ExtractedRelationship(o.key(), f.refTypeName(), f.name(), "ARRAY_OF", "*"));
                } else if (f.normalizedType() == NormalizedType.MAP) {
                    out.add(new ExtractedRelationship(o.key(), f.refTypeName(), f.name(), "MAP_OF", "*"));
                } else {
                    out.add(new ExtractedRelationship(o.key(), f.refTypeName(), f.name(), "COMPOSES", "1"));
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ objects

    private void collect(Discovery<CompilationUnit> d, TypeDeclaration<?> t, String pkg, String enclosing, List<ExtractedObject> out) {
        String qualifiedPrefix = (pkg.isEmpty() ? "" : pkg + ".") + (enclosing == null ? "" : enclosing + ".");
        String reason = dataReason(t, pkg);
        if (reason != null) {
            out.add(object(d, t, pkg, enclosing, qualifiedPrefix, reason));
        }
        String nestedEnclosing = (enclosing == null ? "" : enclosing + ".") + t.getNameAsString();
        for (BodyDeclaration<?> member : t.getMembers()) {
            if (member instanceof TypeDeclaration<?> nested) collect(d, nested, pkg, nestedEnclosing, out);
        }
    }

    /** Why the type is taken as a data class, or null to skip it. */
    private static String dataReason(TypeDeclaration<?> t, String pkg) {
        Set<String> annotations = names(t.getAnnotations());
        for (String a : annotations) if (NOT_DATA.contains(a)) return null;
        if (t instanceof AnnotationDeclaration) return null;
        if (t instanceof RecordDeclaration) return "a record";
        if (t instanceof EnumDeclaration) return "an enum";
        if (!(t instanceof ClassOrInterfaceDeclaration c) || c.isInterface()) return null;
        boolean hasFields = c.getFields().stream().anyMatch(f -> !f.isStatic());
        if (!hasFields) return null;
        if (annotations.contains("Entity")) return "a JPA entity (@Entity)";
        for (String a : annotations) if (DATA_ANNOTATIONS.contains(a)) return "annotated @" + a;
        for (FieldDeclaration f : c.getFields()) {
            for (String a : names(f.getAnnotations())) if (FIELD_DATA_ANNOTATIONS.contains(a)) return "has fields annotated @" + a;
        }
        String name = c.getNameAsString();
        for (String s : DATA_SUFFIXES) if (name.endsWith(s) && name.length() > s.length()) return "named …" + s;
        for (String seg : pkg.split("\\.")) if (DATA_PACKAGES.contains(seg)) return "in a \"" + seg + "\" package";
        return null;
    }

    private ExtractedObject object(Discovery<CompilationUnit> d, TypeDeclaration<?> t, String pkg, String enclosing,
                                   String qualifiedPrefix, String reason) {
        String name = t.getNameAsString();
        String qualified = qualifiedPrefix + name;
        Set<String> annotations = names(t.getAnnotations());
        String type = t instanceof RecordDeclaration ? "JAVA_RECORD" : t instanceof EnumDeclaration ? "JAVA_ENUM"
                : annotations.contains("Entity") ? "JPA_ENTITY" : annotations.contains("Embeddable") ? "JPA_EMBEDDABLE" : "JAVA_CLASS";
        Map<String, Object> metadata = Extraction.Result.map();
        Map<String, Object> inferred = Extraction.Result.map();
        inferred.put("dataClassReason", reason);
        String domain = domainFromPackage(pkg);
        if (domain != null) inferred.put("businessDomain", Map.of("value", domain, "basis", "package " + pkg));
        String parent = null;
        List<ExtractedField> fields = new ArrayList<>();
        if (t instanceof ClassOrInterfaceDeclaration c) {
            if (c.isAbstract()) metadata.put("abstract", true);
            if (!c.getExtendedTypes().isEmpty()) parent = c.getExtendedTypes().get(0).getNameAsString();
            if (!c.getImplementedTypes().isEmpty()) metadata.put("implements", c.getImplementedTypes().stream().map(ClassOrInterfaceType::getNameAsString).toList());
            if (!c.getTypeParameters().isEmpty()) metadata.put("typeParameters", c.getTypeParameters().stream().map(Node::toString).toList());
            int position = 0;
            for (FieldDeclaration f : c.getFields()) {
                if (f.isStatic()) continue;
                for (VariableDeclarator v : f.getVariables()) {
                    fields.add(field(d, v.getNameAsString(), v.getType(), f.getAnnotations(), javadoc(f), v.getInitializer().orElse(null),
                            line(v), position++, c.getTypeParameters().stream().map(tp -> tp.getNameAsString()).toList()));
                }
            }
            annotationValue(c.getAnnotationByName("Table"), "name").ifPresent(v -> metadata.put("table", v));
        } else if (t instanceof RecordDeclaration r) {
            if (!r.getImplementedTypes().isEmpty()) metadata.put("implements", r.getImplementedTypes().stream().map(ClassOrInterfaceType::getNameAsString).toList());
            int position = 0;
            for (com.github.javaparser.ast.body.Parameter p : r.getParameters()) {
                fields.add(field(d, p.getNameAsString(), p.getType(), p.getAnnotations(), null, null, line(p), position++,
                        r.getTypeParameters().stream().map(tp -> tp.getNameAsString()).toList()));
            }
        } else if (t instanceof EnumDeclaration e) {
            metadata.put("enumValues", e.getEntries().stream().map(EnumConstantDeclaration::getNameAsString).toList());
        }
        String description = javadoc(t);
        Optional<String> schemaDescription = annotationValue(t.getAnnotationByName("Schema"), "description");
        if (description == null && schemaDescription.isPresent()) description = schemaDescription.get();
        Integer start = t.getRange().map(r -> r.begin.line).orElse(null);
        Integer end = t.getRange().map(r -> r.end.line).orElse(null);
        return new ExtractedObject("java:" + qualified, name, qualified, type, Technology.JAVA, pkg.isEmpty() ? null : pkg, description,
                parent, enclosing == null ? null : (pkg.isEmpty() ? "" : pkg + ".") + enclosing, start, end,
                t.getAnnotations().stream().map(Node::toString).toList(), metadata, inferred, source(d.file(), start, end), fields);
    }

    // ------------------------------------------------------------------ fields

    private ExtractedField field(Discovery<CompilationUnit> d, String name, Type type, NodeList<AnnotationExpr> annotations, String doc,
                                 Expression initializer, Integer line, int position, List<String> typeVariables) {
        Map<String, Object> constraints = Extraction.Result.map();
        Set<String> names = names(annotations);
        String serialized = null;
        boolean required = false;
        Boolean nullable = null;
        Integer lengthMin = null, lengthMax = null, precision = null, scale = null;
        String description = doc;

        TypeInfo info = typeInfo(type, typeVariables);
        if (info.unresolvedVariable != null) {
            Unsupported u = new Unsupported("generic type variable", line,
                    "field " + name + " has the type parameter " + info.unresolvedVariable + ": its actual type depends on the use");
            if (!d.unsupported().contains(u)) d.unsupported().add(u);
        }
        if (type instanceof PrimitiveType) {
            nullable = false;
            constraints.put("primitive", true);
        }
        for (AnnotationExpr a : annotations) {
            String n = a.getNameAsString();
            n = n.substring(n.lastIndexOf('.') + 1);
            switch (n) {
                case "NotNull", "NonNull", "Nonnull" -> {
                    required = true;
                    nullable = false;
                }
                case "NotBlank" -> {
                    required = true;
                    nullable = false;
                    constraints.put("notBlank", true);
                }
                case "NotEmpty" -> {
                    required = true;
                    nullable = false;
                    constraints.put("notEmpty", true);
                }
                case "Nullable", "CheckForNull" -> nullable = true;
                case "Size", "Length" -> {
                    Integer min = intValue(a, "min"), max = intValue(a, "max");
                    if (info.normalized == NormalizedType.ARRAY || info.normalized == NormalizedType.MAP) {
                        if (min != null) constraints.put("minItems", min);
                        if (max != null) constraints.put("maxItems", max);
                    } else {
                        lengthMin = min;
                        lengthMax = max;
                    }
                }
                case "Min", "DecimalMin" -> value(a, "value").ifPresent(v -> constraints.put("minimum", v));
                case "Max", "DecimalMax" -> value(a, "value").ifPresent(v -> constraints.put("maximum", v));
                case "Positive" -> constraints.put("positive", true);
                case "PositiveOrZero" -> constraints.put("positiveOrZero", true);
                case "Negative" -> constraints.put("negative", true);
                case "NegativeOrZero" -> constraints.put("negativeOrZero", true);
                case "Past", "PastOrPresent", "Future", "FutureOrPresent" -> constraints.put("temporal", n);
                case "Pattern" -> annotationValue(Optional.of(a), "regexp").ifPresent(v -> constraints.put("pattern", v));
                case "Email" -> constraints.put("format", "email");
                case "Digits" -> {
                    Integer integer = intValue(a, "integer"), fraction = intValue(a, "fraction");
                    if (integer != null) precision = integer + (fraction == null ? 0 : fraction);
                    if (fraction != null) scale = fraction;
                }
                case "Column" -> {
                    Integer len = intValue(a, "length"), prec = intValue(a, "precision"), sc = intValue(a, "scale");
                    if (len != null && lengthMax == null) lengthMax = len;
                    if (prec != null && prec > 0) precision = prec;
                    if (sc != null && sc > 0) scale = sc;
                    value(a, "nullable").ifPresent(v -> constraints.put("columnNullable", v));
                    annotationValue(Optional.of(a), "name").ifPresent(v -> constraints.put("column", v));
                    if ("true".equals(value(a, "unique").orElse(null))) constraints.put("unique", true);
                }
                case "Id", "EmbeddedId" -> constraints.put("identifier", true);
                case "GeneratedValue" -> constraints.put("generated", true);
                case "JsonProperty" -> {
                    annotationValue(Optional.of(a), "value").ifPresent(v -> { if (!v.isEmpty()) constraints.put("jsonName", v); });
                    if ("true".equals(value(a, "required").orElse(null))) required = true;
                }
                case "SerializedName" -> annotationValue(Optional.of(a), "value").ifPresent(v -> constraints.put("jsonName", v));
                case "JsonIgnore" -> constraints.put("serialized", false);
                case "JsonFormat" -> annotationValue(Optional.of(a), "pattern").ifPresent(v -> constraints.put("format", v));
                case "Schema" -> {
                    if (description == null) description = annotationValue(Optional.of(a), "description").orElse(null);
                    annotationValue(Optional.of(a), "example").ifPresent(v -> constraints.put("example", v));
                    String mode = value(a, "requiredMode").orElse("");
                    if (mode.endsWith("REQUIRED") && !mode.endsWith("NOT_REQUIRED")) required = true;
                    if ("true".equals(value(a, "required").orElse(null))) required = true;
                }
                case "Enumerated" -> constraints.put("enumStorage", value(a, "value").orElse("ORDINAL"));
                case "Lob" -> constraints.put("lob", true);
                case "Transient" -> constraints.put("persisted", false);
                case "Valid" -> constraints.put("cascadeValidation", true);
                default -> {
                }
            }
        }
        if (constraints.containsKey("jsonName")) serialized = (String) constraints.remove("jsonName");
        else if (!Boolean.FALSE.equals(constraints.get("serialized"))) serialized = name;
        if (info.normalized == NormalizedType.DATE_TIME && constraints.get("format") == null && info.raw.equals("LocalDateTime")) {
            constraints.put("timeZone", "none (LocalDateTime)");
        }
        String defaultValue = initializer == null ? null : literal(initializer);
        return new ExtractedField(name, serialized, type.asString(), info.normalized, info.item, info.ref, lengthMin, lengthMax,
                precision, scale, required, nullable, defaultValue, constraints, List.of(), description,
                annotations.stream().map(Node::toString).toList(), line);
    }

    private record TypeInfo(String raw, NormalizedType normalized, NormalizedType item, String ref, String unresolvedVariable) {
    }

    private static TypeInfo typeInfo(Type type, List<String> typeVariables) {
        if (type instanceof ArrayType a) {
            if (a.getComponentType().asString().equals("byte")) return new TypeInfo("byte[]", NormalizedType.BINARY, null, null, null);
            TypeInfo inner = typeInfo(a.getComponentType(), typeVariables);
            return new TypeInfo(a.asString(), NormalizedType.ARRAY, inner.normalized, inner.ref, inner.unresolvedVariable);
        }
        if (type instanceof PrimitiveType p) {
            return new TypeInfo(p.asString(), scalar(p.asString()), null, null, null);
        }
        if (type instanceof ClassOrInterfaceType c) {
            String simple = c.getNameAsString();
            List<Type> args = c.getTypeArguments().map(List::copyOf).orElse(List.of());
            if ((simple.equals("Optional") || simple.equals("Mono")) && args.size() == 1) return typeInfo(args.getFirst(), typeVariables);
            if (COLLECTIONS.contains(simple)) {
                if (args.isEmpty()) return new TypeInfo(simple, NormalizedType.ARRAY, NormalizedType.UNKNOWN, null, null);
                TypeInfo inner = typeInfo(args.getFirst(), typeVariables);
                return new TypeInfo(simple, NormalizedType.ARRAY, inner.normalized, inner.ref, inner.unresolvedVariable);
            }
            if (MAPS.contains(simple)) {
                if (args.size() < 2) return new TypeInfo(simple, NormalizedType.MAP, NormalizedType.UNKNOWN, null, null);
                TypeInfo value = typeInfo(args.get(1), typeVariables);
                return new TypeInfo(simple, NormalizedType.MAP, value.normalized, value.ref, value.unresolvedVariable);
            }
            if (typeVariables.contains(simple)) return new TypeInfo(simple, NormalizedType.UNKNOWN, null, null, simple);
            NormalizedType s = scalar(simple);
            if (s != NormalizedType.UNKNOWN) return new TypeInfo(simple, s, null, null, null);
            if (simple.equals("Object") || simple.equals("JsonNode") || simple.equals("ObjectNode")) {
                return new TypeInfo(simple, NormalizedType.UNKNOWN, null, null, null);
            }
            return new TypeInfo(simple, NormalizedType.OBJECT, null, simple, null);
        }
        return new TypeInfo(type.asString(), NormalizedType.UNKNOWN, null, null, null);
    }

    static NormalizedType scalar(String simple) {
        return switch (simple) {
            case "String", "char", "Character", "CharSequence", "StringBuilder" -> NormalizedType.STRING;
            case "int", "Integer", "short", "Short", "byte", "Byte", "AtomicInteger" -> NormalizedType.INTEGER;
            case "long", "Long", "BigInteger", "AtomicLong" -> NormalizedType.LONG;
            case "BigDecimal" -> NormalizedType.DECIMAL;
            case "double", "Double", "float", "Float" -> NormalizedType.NUMBER;
            case "boolean", "Boolean", "AtomicBoolean" -> NormalizedType.BOOLEAN;
            case "LocalDate", "Year", "YearMonth" -> NormalizedType.DATE;
            case "LocalDateTime", "OffsetDateTime", "ZonedDateTime", "Instant", "Date", "Timestamp", "Calendar", "GregorianCalendar" -> NormalizedType.DATE_TIME;
            case "LocalTime", "OffsetTime", "Time" -> NormalizedType.TIME;
            case "UUID" -> NormalizedType.UUID;
            case "Blob", "ByteBuffer", "InputStream", "MultipartFile", "Resource" -> NormalizedType.BINARY;
            case "Currency", "Locale", "ZoneId", "URI", "URL", "Duration", "Period" -> NormalizedType.STRING;
            default -> NormalizedType.UNKNOWN;
        };
    }

    // ------------------------------------------------------------------ helpers

    /** "customer" from com.acme.customer.dto: the segment before a data-layer name. An inference, kept as one. */
    static String domainFromPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        String[] segs = pkg.split("\\.");
        for (int i = 1; i < segs.length; i++) {
            if (DATA_PACKAGES.contains(segs[i]) || segs[i].equals("api") || segs[i].equals("web")) {
                String candidate = segs[i - 1];
                if (!Set.of("com", "org", "net", "io", "dev", "app", "main", "src").contains(candidate) && i >= 2) return candidate;
            }
        }
        return null;
    }

    private static Set<String> names(NodeList<AnnotationExpr> annotations) {
        Set<String> out = new LinkedHashSet<>();
        for (AnnotationExpr a : annotations) {
            String n = a.getNameAsString();
            out.add(n.substring(n.lastIndexOf('.') + 1));
        }
        return out;
    }

    private static String jpaAssociation(List<String> annotations) {
        for (String a : annotations) {
            for (String j : List.of("OneToMany", "ManyToMany", "ManyToOne", "OneToOne")) if (a.startsWith("@" + j)) return j;
        }
        return null;
    }

    private static Optional<String> annotationValue(Optional<AnnotationExpr> annotation, String key) {
        if (annotation.isEmpty()) return Optional.empty();
        AnnotationExpr a = annotation.get();
        Expression e = null;
        if (a instanceof SingleMemberAnnotationExpr s && key.equals("value")) e = s.getMemberValue();
        if (a instanceof NormalAnnotationExpr n) {
            for (MemberValuePair p : n.getPairs()) if (p.getNameAsString().equals(key)) e = p.getValue();
        }
        if (e == null) return Optional.empty();
        if (e instanceof StringLiteralExpr s) return Optional.of(s.asString());
        if (e instanceof TextBlockLiteralExpr t) return Optional.of(t.asString());
        return Optional.of(e.toString());
    }

    private static Optional<String> value(AnnotationExpr a, String key) {
        Optional<String> v = annotationValue(Optional.of(a), key);
        return v.map(s -> s.startsWith("\"") && s.endsWith("\"") && s.length() > 1 ? s.substring(1, s.length() - 1) : s);
    }

    private static Integer intValue(AnnotationExpr a, String key) {
        try {
            return value(a, key).map(String::trim).map(Integer::parseInt).orElse(null);
        } catch (NumberFormatException e) {
            return null; // a constant: kept in the annotation text
        }
    }

    private static String literal(Expression e) {
        if (e instanceof StringLiteralExpr s) return s.asString();
        if (e instanceof LiteralExpr || e instanceof FieldAccessExpr || e instanceof NameExpr || e instanceof UnaryExpr) return e.toString();
        if (e instanceof ObjectCreationExpr || e instanceof MethodCallExpr) return e.toString().length() > 200 ? null : e.toString();
        return null;
    }

    private static String javadoc(Node n) {
        if (n instanceof NodeWithJavadoc<?> j) {
            return j.getJavadoc().map(doc -> doc.getDescription().toText().strip()).filter(s -> !s.isEmpty()).orElse(null);
        }
        return null;
    }

    private static Integer line(Node n) {
        return n.getRange().map(r -> r.begin.line).orElse(null);
    }

    /** The lines of the definition, exactly as written. */
    static String source(SourceFile file, Integer start, Integer end) {
        if (start == null || end == null) return null;
        String[] lines = file.content().split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(1, start); i <= Math.min(end, lines.length); i++) sb.append(lines[i - 1]).append('\n');
        return sb.length() > 200_000 ? sb.substring(0, 200_000) : sb.toString();
    }
}
