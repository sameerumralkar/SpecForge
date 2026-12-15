import type { HelpBundle } from './types'

/** Help for every SpecForge screen and field. */
export const BASE_HELP: HelpBundle = {
  screens: {
    home: {
      title: 'Home',
      summary: 'The landing page: pick a project, then jump straight to its Capabilities, Endpoints, Object inventory or Field inventory.',
      sections: [
        { heading: 'What you can do', items: [
          'Project: choose the project the cards open. The page opens on the project you last had open.',
          'Click a card to open that page of the project. Each card shows how much the project holds: capabilities and how many APIs are mapped, endpoints (REST and async), objects, and fields.',
          'With no projects yet: add the Order Service sample, start an empty project, or import OpenAPI/AsyncAPI files or a SpecForge export.',
          'Spec Builder, at the top left of every page, brings you back here.',
        ] },
      ],
      tips: ['Error codes, the API spec, generated code and diagrams are in the project\'s left menu.'],
      guide: '§ 2 A quick tour, § 3 Create a project',
    },
    library: {
      title: 'Shared library',
      summary: 'One field inventory, object inventory and set of error codes for every project. Projects copy what they need from it.',
      sections: [
        { heading: 'What this is', items: [
          'The library holds fields, objects and error codes, like a project\'s inventories, but for all projects at once. It has no endpoints and generates nothing.',
          'It was first filled from the projects\' own inventories: the same item in several projects became one library item; different items with the same name were kept apart under numbered names.',
        ] },
        { heading: 'How projects use it', items: [
          'In a project\'s Field inventory, Object inventory or Error codes: Add from library… copies items in. An object brings the objects it holds and the error codes its fields use. Items the project already has are reused, not copied twice.',
          'The copies belong to the project: change them freely. Changing the library never changes a project, so a project\'s specs and code only change when you change the project.',
          'A project\'s own item has an Add to library button. Items linked to the library show a Library tag.',
          'In the library, each item says which projects use it.',
        ] },
      ],
      tips: ['Keep shared building blocks (Money, Address, ids, amounts, common error codes) in the library, and project-specific ones in the project.'],
      guide: '§ 5 Build objects and structures',
    },
    endpoints: {
      title: 'Endpoints',
      summary: 'All the project\'s endpoints on one page: REST routes and async channels, with their bodies, responses, processing rules and capabilities.',
      sections: [
        { heading: 'What you can do', items: [
          'Click an endpoint\'s name to open it: its definition, request and response, processing rules, implementation and diagrams.',
          'New endpoint: create a REST or async endpoint.',
          'Show all endpoints, only REST, or only async; find by any word; sort by any column; download the list as CSV.',
          'Capabilities says which capabilities an endpoint is linked to; "not mapped" means none yet.',
        ] },
      ],
      guide: '§ 6 Create endpoints',
    },
    reports: {
      title: 'Reports',
      summary: 'Counts and details across your projects: the projects, the endpoints of each project, the objects, and every field with the object it holds.',
      sections: [
        { heading: 'What this screen is', items: [
          'Four reports, one per tab. Each reads the saved projects as they are now and changes nothing.',
          '1. Projects: how many there are, with each one\'s settings and counts (endpoints, objects, structures, fields, rules, error codes, capabilities, and how many APIs are mapped).',
          '2. Endpoints per project: a count per project (REST, async, with rules, mapped to a capability), then every endpoint with its route, bodies, responses, rules, security and capabilities.',
          '3. Objects: the payloads in the object inventory (or the structures, or both) with their fields, the objects they hold, and everything that uses them.',
          '4. Fields and linked objects: every payload field with the object it holds, if any, and a count of the fields holding each object.',
        ] },
        { heading: 'What you can do', items: [
          'Projects in the report: cover every project, or just one.',
          'Click a column heading to sort by it; click again to reverse, a third time to go back.',
          'Find in the table: show only the rows that mention these words.',
          'CSV: download the rows shown (filtered and sorted, every page) for Excel.',
          'Click a project, endpoint or payload name to open it in the editor.',
        ] },
      ],
      tips: [
        'Objects not used (report 3) and endpoints not mapped to a capability (report 2) point to work left to do.',
        'Hover over a list ending in "+N more" to see all of it.',
      ],
      guide: '§ 15 Reports',
    },
    'capability-map': {
      title: 'Capability map',
      summary: 'One project\'s capabilities, endpoints, objects and fields, linked, to click through both ways: down from an L1 capability to fields, and up from a field to L1.',
      sections: [
        { heading: 'Capability map (top down)', items: [
          'The tree on the left starts folded into the L1 capabilities. A + means an item has children (the number says how many): click it to load them into the tree, down through every level to endpoints, their objects and processing rules, and the objects\' fields. Collapse all folds it back.',
          'Select any item in the tree, or find a capability at any level with the search, to show its radial on the right: the item at the centre, with what is linked to it around it.',
          'Click an item around the centre to make it the centre: the next level of capabilities, down to L8, and the endpoints linked to a capability.',
          'An endpoint shows its objects (and how it uses each) and its processing rules; an object shows its fields. A field that holds an object opens that object; a rule shows the objects it uses.',
          'Clicking in the radial opens the tree to the same place. Back steps out one level; Back to L1 returns to the L1 capability from any level; the trail above the radial jumps to any level. Open in the editor opens the item at the centre.',
          'A field at the centre shows every object it is used in.',
        ] },
        { heading: 'Where used (bottom up)', items: [
          'Click a field to see the objects it is in, an object to see the endpoints that use it (directly, or through an object that holds it) and the objects that hold it.',
          'Click an endpoint to see the capabilities it is linked to, then a capability to go up a level, to L1.',
          'Each click opens a column to the right; click an earlier column, or the trail above, to go back.',
        ] },
      ],
      tips: [
        'Filled circles can be clicked; outlined ones are plain fields, the end of the line.',
        'Endpoints not linked to any capability are listed under the L1 capabilities, so you can still open them.',
      ],
      guide: '§ 16 Capability map',
    },
    overview: {
      title: 'Overview & settings',
      summary: 'The project as a whole: its counts, its settings (name, Java package, version, implementation style), export and delete.',
      sections: [
        { heading: 'What this screen is', items: [
          'The settings here apply to everything generated from the project: the Java package of the code, the version in the specs, and the default implementation style of new endpoints.',
        ] },
        { heading: 'What you can do', items: [
          'Change the settings, then Save.',
          'Generated value classes: a class-name suffix (VO gives OrderVO), their package, and classes with getters and setters or Java records.',
          'Export project (JSON): the whole project as one readable file, for Git or for importing elsewhere.',
          'Delete project: removes the project and everything in it.',
        ] },
      ],
      tips: ['Export the project to Git after each design session: the file reads well in a pull request.'],
      guide: '§ 3 Create a project, § 14 Import and export',
    },
    capabilities: {
      title: 'Capabilities',
      summary: 'Your functional capability model, from L1 (the broadest, e.g. a business domain) to L8 (the most detailed), and the APIs that realise each capability.',
      sections: [
        { heading: 'What this screen is', items: [
          'A tree of what the business does. Each capability sits at a level: L1 at the top, then L2 below it, down to L8.',
          'Each capability can be linked to the APIs (endpoints) that realise it.',
          'The API inventory of a capability shows the APIs linked to it and to every capability below it, so each level shows everything that serves it.',
        ] },
        { heading: 'What you can do', items: [
          'New L1 capability, then "Add L2 capability" and so on from the selected capability.',
          'Edit a capability, or move it under another one (its sub-tree moves with it), and reorder siblings with the arrows.',
          'Link APIs… to choose the APIs of the selected capability. You can also link from an API\'s Definition tab.',
          'Level names: call the levels what your organisation calls them (Domain, Value stream, Capability…).',
          'Classify each capability, at any level, by Channel, Segment and Entity (several of each), and filter the tree by them.',
          'Overview: see the levels and the APIs that are not mapped to any capability yet.',
        ] },
      ],
      tips: [
        'Link an API at the most specific capability it realises: the levels above show it automatically.',
        'A capability with no APIs shows a gap: something the business does that no API supports yet.',
      ],
      guide: '§ 8 Map capabilities',
    },
    database: {
      title: 'Database',
      summary: 'The database design: tables, their columns and keys, the links between tables, indexes and views, for Oracle, MariaDB, PostgreSQL or MySQL.',
      sections: [
        { heading: 'What you can do', items: [
          'Create from objects: a table per object your Persist rules save, with a column per field and links between the tables.',
          'Edit a table: columns (type, size, required, primary key, unique, default, description), which object field each stores, and links to other tables (with what happens on delete).',
          'Indexes: speed up lookups, e.g. on columns that link to another table.',
          'Views: build one from a table, joins and the columns it shows, or write the SELECT yourself.',
          'ER diagram: the tables, their links and the views. DDL: the CREATE statements for any of the four databases, to view or download.',
        ] },
        { heading: 'In the generated code', items: [
          'The entity for an object uses its table, and each field its column.',
          'The schema is a Flyway migration (db/migration/V1__schema.sql) for the project\'s database, with its driver and a profile to connect to it.',
        ] },
      ],
      tips: ['Renaming a table renames the links and views that use it; a table other tables link to can\'t be deleted until the links go.'],
      guide: '§ 22 Database design',
    },
    flows: {
      title: 'Flows',
      summary: 'A journey across your APIs, such as issuing a QR code, paying it, settling it and telling the merchant, drawn as one sequence diagram that links them all.',
      sections: [
        { heading: 'What you can do', items: [
          'From a capability: a flow with every API linked to the capability or below it, in a sensible order.',
          'Put the steps in order, and say who calls each API (Merchant, Customer app, FAST…). For a message an API sends, say who receives it.',
          'Detail: every step of each API (checks, lookups, saves), or only the calls and messages between parties, for a one-page overview.',
          'The diagram is in Mermaid and PlantUML, and is also listed under Diagrams and in the diagrams download.',
        ] },
        { heading: 'How the APIs are linked', items: [
          'A message that one API publishes goes to the broker once; a later step that sends or receives the same channel takes it from there.',
          'A message received from outside (e.g. settlement results) starts from the party you name for that step.',
        ] },
      ],
      tips: ['Flows are part of the project: they travel in the export, and go through approval like everything else.'],
      guide: '§ 12 Diagrams',
    },
    'capability-import': {
      title: 'Import capabilities',
      summary: 'A capability file (Excel, CSV or JSON) read into a draft: compared with your capability map, with possible duplicates and overlaps highlighted, editable, and applied only when you say so.',
      sections: [
        { heading: 'What this screen is', items: [
          'The imported capabilities as a tree (left) beside your existing map (right). Nothing in the map changes until you apply the import.',
          'Each imported capability is compared with the map: already there at the same place, the same code, a similar name (possible duplicate), a name that contains another or a similar description (overlap), an API already linked elsewhere, a duplicate within the file, or deeper than L8.',
          'Drafts are saved: leave and come back from the Capabilities overview.',
        ] },
        { heading: 'What you can do', items: [
          'For each capability choose what applying does: create it as new, merge it into an existing capability (its children go below that one), or skip it with everything below.',
          'Use Merge on a finding to merge into the capability it points at; "Merge the … already in the map" does it for every exact match.',
          'Edit names and codes in place; edit details, move, add or remove capabilities; choose where the import goes (Import under).',
          'Select a row to highlight, in your map, what it was compared with. Filter by duplicates, overlaps or blocking problems.',
          'Apply import when nothing is marked "blocks applying"; or Discard the draft.',
        ] },
      ],
      tips: [
        'Merging fills in a missing code or description of the existing capability and links the APIs; it never renames or moves it.',
        'Templates for Excel (CSV) and JSON are in the import dialog.',
      ],
      guide: '§ 8 Map capabilities (Import capabilities)',
    },
    fields: {
      title: 'Field inventory',
      summary: 'Reusable plain fields (ids, amounts, currencies, e-mails…) with their constraints and error codes, ready to copy into objects and bodies.',
      sections: [
        { heading: 'What this screen is', items: [
          'Fields that recur across payloads, defined once. Adding one to a payload copies it, with its type, constraints and error codes.',
          'Objects are not fields: they live in the object inventory.',
        ] },
        { heading: 'What you can do', items: [
          'New field, Edit, Duplicate, Delete. Deleting an entry leaves the payloads it was copied into alone.',
          'See which payload fields share each name.',
          'In a payload, drag a field from the field inventory panel onto the field list, or click its +.',
        ] },
      ],
      guide: '§ 4 Build the field inventory',
    },
    inventory: {
      title: 'Object inventory',
      summary: 'Reusable objects (Money, Address, Customer…) to build request and response bodies from, plus the structures (the bodies themselves).',
      sections: [
        { heading: 'What this screen is', items: [
          'Objects are building blocks: drag them into a payload\'s fields, or onto a request, response or message body.',
          'Structures are the bodies endpoints send and receive.',
        ] },
        { heading: 'What you can do', items: [
          'New object, Edit, Duplicate, Delete (refused while something uses it; the dialog lists the uses).',
          'Move a payload between the inventory and the structures.',
        ] },
      ],
      guide: '§ 5 Build objects and structures',
    },
    errors: {
      title: 'Error codes',
      summary: 'Every error the API can answer with: a code, a message, a category and an HTTP status, and the fields and rules each one is linked to.',
      sections: [
        { heading: 'What this screen is', items: [
          'The error-code inventory. Codes appear in the specs (x-error-codes), in the generated ErrorCatalog and in every error response.',
        ] },
        { heading: 'What you can do', items: [
          'New error code; filter by category; search.',
          'Link: tie a code to payload fields and processing rules.',
          'Edit or delete a code. Deleting it removes it from every field, rule and check.',
        ] },
      ],
      tips: ['A failed check uses its own code, else the first code of the field it checks, else the rule\'s first code.'],
      guide: '§ 9 Manage error codes',
    },
    spec: {
      title: 'API spec',
      summary: 'The OpenAPI 3.1 (REST) and AsyncAPI 3.0 (async) documents generated from the saved project, with their validation problems.',
      sections: [
        { heading: 'What this screen is', items: [
          'A read-only view of the specs. They change when you save changes to the project.',
          'Each document is checked against the official JSON Schema, by swagger-parser (OpenAPI) and by resolving every $ref; problems are listed underneath.',
        ] },
        { heading: 'What you can do', items: [
          'Switch between YAML and JSON, and between OpenAPI and AsyncAPI.',
          'Download a document, or Generate → Spec for both as a zip.',
          'Compare with an earlier snapshot to see what a change did.',
        ] },
      ],
      guide: '§ 10 Check the API spec',
    },
    code: {
      title: 'Generated code',
      summary: 'The Spring Boot + Apache Camel project generated from the design, file by file. It compiles as is.',
      sections: [
        { heading: 'What this screen is', items: [
          'A read-only view of the generated Maven project: DTOs, controllers, services or Camel routes, listeners, entities, clients, mappers and error handling.',
          'Generation is blocked while rule chains have warnings or the generator finds a problem; they are listed here.',
        ] },
        { heading: 'What you can do', items: [
          'Browse the files; Generate → Code downloads the zip.',
          'Save snapshot, and Compare with an earlier one to review what a design change does to the code.',
          'Libraries… shows every library in the generated pom.xml and why, and adds more: a cache for enrich look-ups, JsonPath, MapStruct, Resilience4j, Actuator, OpenAPI UI, or any library by its Maven coordinates.',
        ] },
      ],
      guide: '§ 11 Generate code',
    },
    diagrams: {
      title: 'Diagrams',
      summary: 'Sequence and class diagrams for every endpoint, and an overview, in Mermaid or PlantUML.',
      sections: [
        { heading: 'What you can do', items: [
          'Switch notation (Mermaid or PlantUML) and between the drawing and its source.',
          'Zoom, fit to width, and export one diagram as .mmd, .puml, .svg or .png.',
          'Generate → Diagrams downloads all of them in both notations.',
        ] },
      ],
      guide: '§ 12 Diagrams',
    },
    payload: {
      title: 'Payload editor',
      summary: 'One payload: an inventory object or a structure (a body), its fields in order with their constraints and error codes, and a JSON example.',
      sections: [
        { heading: 'What this screen is', items: [
          'Payloads are the shapes of your data. Renaming one updates every reference.',
          'The panels on the right are the field inventory and the object inventory: drag from them onto the field list.',
        ] },
        { heading: 'What you can do', items: [
          'Add fields by hand, or from the inventories; reorder and remove them.',
          'Open a field\'s constraints (the tune icon) for limits, pattern, allowed values, format, description, example and error codes.',
          'Save a plain field to the field inventory with its bookmark button.',
          'Used by lists every place the payload is used.',
        ] },
      ],
      guide: '§ 5 Build objects and structures',
    },
    'endpoint-definition': {
      title: 'Endpoint: Definition',
      summary: 'What the endpoint is: its name, summary, tags and kind (REST or async), its method and path or its channel, and the capabilities it realises.',
      sections: [
        { heading: 'What you can do', items: [
          'Name it (the operation id), describe it, and tag it (the first tag groups it in the menu and the generated code).',
          'REST: choose the method and path; path parameters follow the {names} in the path.',
          'Async: choose the channel, SEND or RECEIVE, and the protocol.',
          'Link it to the capabilities it realises (saved straight away).',
        ] },
      ],
      guide: '§ 6 Create endpoints',
    },
    'endpoint-io': {
      title: 'Endpoint: Request / Response',
      summary: 'What goes in and out: parameters, request body, responses per status and security for REST; the message and headers for async.',
      sections: [
        { heading: 'What you can do', items: [
          'Add path, query and header parameters.',
          'Pick the request body and a body for each response, or drag an object from the inventory panel onto them.',
          'Add a response for every status the endpoint can answer with, errors included.',
        ] },
      ],
      guide: '§ 6 Create endpoints',
    },
    'endpoint-rules': {
      title: 'Endpoint: Processing rules',
      summary: 'The steps the endpoint runs, in order: validate, transform, enrich, route, persist, publish, split/aggregate and error handling.',
      sections: [
        { heading: 'What you can do', items: [
          'Add rule, then edit, reorder (drag, or ↑/↓) and delete rules.',
          'Give a rule a condition so it runs only when it is true.',
          'Read the plain-English summary of the chain, and fix its warnings: code generation waits for them.',
        ] },
      ],
      guide: '§ 7 Add processing rules',
    },
    'endpoint-implementation': {
      title: 'Endpoint: Implementation',
      summary: 'How the endpoint is generated: a plain Spring service method, or an Apache Camel route; and what each rule becomes in that style.',
      sections: [
        { heading: 'What you can do', items: [
          'Choose the style for this endpoint, or keep the project default.',
          'Read, rule by rule, what will be generated.',
        ] },
      ],
      guide: '§ 6 Implementation styles',
    },
    'endpoint-dependencies': {
      title: 'Endpoint: Dependencies',
      summary: 'Everything this endpoint needs, resolved: the objects of its request and responses and every object inside them, the objects its steps use, its error codes, the services its enrich steps call, and the libraries of its code.',
      sections: [
        { heading: 'What this screen is', items: [
          'Objects: each with why it is needed (request body, response 201, inside Order (items), sent to customer-service…).',
          'Services it calls: each enrich step with the API it is linked to, the object it sends and the one it answers with.',
          'Things to check: what is missing, such as a request without an object, an enrich step without a response object, or error codes whose status the responses do not list.',
        ] },
        { heading: 'What you can do', items: [
          'Add the responses: adds a response for each status the error codes answer with, described by those codes.',
          'Download with dependencies: a zip of the endpoint\'s spec, a self-contained JSON Schema per object, the dependency list and (with Include code) a Maven project of this endpoint alone.',
          'Change libraries…: add a cache for enrich look-ups, JsonPath, MapStruct and others to the generated code.',
        ] },
      ],
      guide: '§ 6 Create endpoints, § 11 Generate code',
    },
    'endpoint-diagrams': {
      title: 'Endpoint: Diagrams',
      summary: 'This endpoint\'s sequence diagram (its steps, branches, retries and error exits) and its class diagram.',
      sections: [{ heading: 'What you can do', items: ['Switch between sequence and class diagrams, and between Mermaid and PlantUML.'] }],
      guide: '§ 12 Diagrams',
    },
  },

  fields: {
    // Projects
    'name': 'The name you see for this item everywhere. Names must be unique where they are used.',
    'project name (optional)': 'The name of the new project. Leave it empty to use the name in the imported file.',
    'base package': 'The Java package of the generated code, e.g. com.acme.payments.',
    'base package (optional)': 'The Java package of the generated code. Leave it empty to derive one from the imported file.',
    'version': 'The API version, written into the specs and the generated project (e.g. 1.0.0).',
    'description': 'Free text: what this is for and anything a reader should know. It goes into the specs and the generated code where it fits.',
    'description (optional)': 'Free text: what this is for and anything a reader should know.',
    'default implementation style': 'How new endpoints are generated unless they choose otherwise: plain Spring services, or Apache Camel routes.',
    'allow payloads to refer to each other in a circle (e.g. a tree of categories)': 'Off by default, because a loop between payloads is usually a mistake. Turn it on for recursive data such as a category tree.',
    'files to import': 'OpenAPI 3.0/3.1 or AsyncAPI 2.x/3.0 files (YAML or JSON), or one SpecForge project export. Several spec files become one project.',
    'project': 'The project you are working on. Switch projects here.',
    'class name suffix': 'Added to the name of every generated value class (one per payload): VO gives OrderVO. Leave it empty for none. The API spec keeps the payload names.',
    'package': 'The package of the generated value classes, under the base package: vo gives com.acme.vo. "dto" by default.',
    'written as': 'Classes with getters and setters, or Java records: immutable, with a withX(...) copy method per field. Generated services, routes and stores use whichever you choose.',

    // Fields and payloads
    'type': 'The kind of value. OBJECT holds another payload; ARRAY holds a list of an item type.',
    'item type': 'For an ARRAY field: the type of each item.',
    'object': 'For an OBJECT field, or a list of objects: the payload it holds.',
    'required': 'Ticked: the field must always be present. Checks and Bean Validation enforce it.',
    'format': 'A standard format for the value, e.g. email, uri, date-time or iso-4217. It goes into the specs.',
    'example': 'A typical value. It goes into the specs as an example.',
    'min length': 'The fewest characters allowed.',
    'max length': 'The most characters allowed.',
    'min items': 'The fewest items the list may hold.',
    'max items': 'The most items the list may hold.',
    'minimum': 'The smallest value allowed.',
    'maximum': 'The largest value allowed.',
    'pattern (regex)': 'A regular expression the whole value must match, e.g. [A-Z]{3} for a currency code.',
    'allowed values': 'The only values allowed. Type a value and press Enter for each. Leave empty to allow any text.',
    'error codes': 'The error codes this field (or step) can fail with. Checks on the field use the first one.',
    'kind of payload': 'Inventory object: a reusable building block. Structure: a request, response or message body.',
    'linked capabilities': 'The capabilities this API realises. It then shows in their API inventory and in that of every level above.',

    // Endpoints
    'name (operation id)': 'The operation id, e.g. createOrder: the method name in the generated code and the operationId in the spec.',
    'summary': 'One line saying what it does. Shown in the specs and the menu.',
    'tags': 'Groups for the endpoint. The first tag groups it in the menu, the specs and the generated code.',
    'method': 'The HTTP method: GET reads, POST creates, PUT replaces, PATCH changes part, DELETE removes.',
    'path': 'The URL path, e.g. /orders/{orderId}. Each {name} becomes a path parameter.',
    'channel / topic': 'The topic or queue the message goes to or comes from, e.g. orders.created.',
    'operation': 'SEND: this service publishes the message. RECEIVE: it listens for it.',
    'protocol': 'The messaging system: Kafka, JMS or AMQP (RabbitMQ).',
    'request body': 'The payload the caller sends. Drag an object from the inventory panel onto it, or pick one.',
    'message payload': 'The payload of the message. Drag an object from the inventory panel onto it, or pick one.',
    'security': 'How callers authenticate: a bearer JWT, an API key, basic auth or OAuth 2.',
    'payload': 'The payload (body) used here.',

    // Rules
    'condition': 'Optional: an expression; the rule runs only when it is true, e.g. amount.value > 3000.',
    'only when (optional)': 'Optional: an expression; the rule runs only when it is true, e.g. amount.value > 3000.',
    'field': 'The field this applies to. Use dots for nested fields (payer.accountId) and [] for list items (items[].quantity).',
    'check': 'The kind of check: required, not blank, pattern, minimum, maximum, length, or a custom expression.',
    'kind': 'What sort of item this is.',
    'value': 'The value the check compares with: a number, a length, a pattern, or (for CUSTOM) an expression that must be true.',
    'message (optional)': 'What the caller sees when this fails. Leave empty to use the error code\'s message.',
    'message': 'The text callers see.',
    'error code (optional)': 'The error code this check answers with. Leave empty to use the field\'s first code, else the rule\'s.',
    'error codes of this step': 'The error codes this step can fail with. A failed check without its own code uses the first one.',
    'http status on failure': 'The HTTP status a failed check answers with when its error code doesn\'t set one (usually 400).',
    'map to payload': 'The payload this step turns the current data into. Later steps work on it.',
    'expression': 'A calculation using fields, values, operators and functions, e.g. sum(items[].quantity * items[].unitPrice).',
    'expression syntax': 'Fields, values, operators (== != < > and or not + - * /) and functions such as now(), sum() and oneOf().',
    'service name': 'The other service to call, e.g. customer-service. A REST client is generated for it.',
    // Administration -> Logs
    'at least': 'The least serious entries to show: ERROR only, WARN and up, INFO and up, or DEBUG (everything; only there while detailed logging is on).',
    'containing': 'Show entries containing this text anywhere: a user, a project, an action such as SIGN_IN_FAILED, an error.',
    'request': 'Show one request: every line logged while it ran. Error messages in SpecForge give it as "Reference".',
    'follow': 'Refresh every 5 seconds, to watch what happens.',
    'detailed logging': 'Also log every read and more detail of what each feature does, until SpecForge restarts. Turn it on to chase a problem.',
    'url': 'The path to call on that service, e.g. /customers/{customerId}; {names} come from fields or parameters.',
    'response payload (optional)': 'The payload the other service answers with.',
    'other libraries (maven coordinates, one per line)': 'Any other library for the generated pom.xml: group:artifact for one Spring Boot manages, group:artifact:version otherwise, with :runtime, :provided or :test for a scope.',
    'api being called': 'One of this project\'s REST APIs. The step then uses its method, path, request and response objects, and follows any change to them; the bundle and the Dependencies tab show the link.',
    'url (optional)': 'Leave empty to call the chosen API\'s path on the service\'s base URL; give a full URL to call it somewhere else.',
    'request object (sent)': 'The object sent as the body. It is built from the current object by matching field names (a MapStruct mapper is generated). Leave it to send the API\'s request object, or the current object as it is.',
    'response object': 'The object the service answers with; it can be stored in a field of the current object. Leave it to use the API\'s success response.',
    'store result in field': 'The field of the current payload that receives the answer.',
    'timeout (ms)': 'How long to wait for the other service before failing with a timeout.',
    'camel mode': 'enrich: call and merge the answer. pollEnrich: poll a source (such as a queue) for a message to merge.',
    'if': 'The condition for this branch: an expression such as status == \'PAID\'. The first true branch is taken.',
    'branch name': 'A short name for this branch, used in the generated code and diagrams.',
    'then': 'What happens on this branch, in words. The generated code leaves a TODO for it.',
    'otherwise (optional)': 'What happens when no branch condition is true.',
    'what happens (optional)': 'What happens on this branch, in words.',
    'entity name': 'The name of the stored record, e.g. OrderEntity. A JPA entity and repository are generated for it.',
    'id field': 'The field that holds the record\'s id.',
    'load into field (optional)': 'Only for loading a record: put it into this field and keep the current payload. Empty: the record replaces the payload.',
    'topic / destination': 'Where the event is published, e.g. orders.created.',
    'event payload': 'The payload published. Default: the current payload.',
    'message key field': 'The field used as the message key, so related messages keep their order (e.g. orderId).',
    'list to split': 'The list field whose items are processed one by one.',
    'process items in parallel': 'Process the items at the same time instead of one after another.',
    'item field to add up': 'For "add up a field": the field of each result to total.',
    'on errors': 'Which kinds of failure this handles: any, validation, a service that is down, a timeout, storage or messaging.',
    'applies to': 'The step whose failures are handled, or the whole chain.',
    'attempts': 'How many times to try in total before giving up.',
    'backoff (ms)': 'How long to wait before the first retry.',
    'backoff multiplier': 'Each retry waits this many times longer than the one before (2 doubles the wait).',
    'retry': 'Try again when the step fails, with a growing wait between attempts.',
    'fallback': 'What to answer when retries are used up: an error response, or a default response.',
    'dead-letter destination (optional)': 'Where messages that still fail are sent, so none are lost, e.g. payments.completed.DLT.',
    'http status': 'The HTTP status callers get. Leave empty to use the category\'s default.',

    // Error codes
    'code': 'A stable code in upper case, e.g. PAY-001. Callers handle the code; the message may change.',
    'category': 'The kind of error. Each has a default HTTP status: validation 400, business 422, not found 404, conflict 409, security 403, downstream 503, timeout 504, others 500.',
    'filter by category': 'Show only the codes of one category.',

    // Capabilities
    'capability file': 'An Excel workbook (.xlsx), CSV/TSV or JSON file of capabilities. It is read into a draft you review before anything changes.',
    'import under': 'Where the import goes: at the top of the map (its top capabilities become L1), or below an existing capability.',
    'place in the import': 'The imported capability this one sits below, or the top of the import.',
    'apis to link': 'Endpoint names linked to this capability when the import is applied. Names that are not in the project are ignored.',
    database: 'The database the DDL, the ER diagram and the generated code\'s migration are written for: Oracle, MariaDB, PostgreSQL or MySQL.',
    'table name': 'The table\'s name in the database: letters, digits and _, starting with a letter, e.g. qr_code.',
    'stores the object': 'The object whose records the table stores: its generated entity uses this table, and each field the column that stores it.',
    'view name': 'The view\'s name in the database.',
    'from table': 'The table the view starts from; join more tables below.',
    'select statement': 'The view\'s SELECT, written by hand. It goes into the DDL as is, so use SQL every database you need accepts.',
    'only rows where (optional)': 'A condition on the rows the view shows, e.g. payment.status <> \'REJECTED\'.',
    'indexed columns': 'The columns the index covers, in order.',
    'index name': 'Left empty, a name is made from the table and columns.',
    'ddl for': 'Which database to write the DDL for.',
    detail: 'Every step of each API (its checks, lookups and saves), or only the calls and messages between the parties, for a one-page overview.',
    application: 'The application this endpoint belongs to, from the list admins keep (Administration → Applications and repositories). Choose None to leave it empty.',
    repository: 'The repository the endpoint\'s code lives in, e.g. payments/card-api, from the list admins keep.',
    'channels (optional)': 'The channels that offer this capability, e.g. PIB or TMRW. Pick several if it serves several. The list is kept by admins (Administration → Channel, segment, entity).',
    'segments (optional)': 'The customer segments it serves, e.g. P – PFS Mass or B – Corporate Banking. Pick several if needed.',
    'entities (optional)': 'The legal entities (countries) it applies to, e.g. SG or MY. Pick several if needed.',
    channel: 'Show only capabilities offered on any of the chosen channels (with the capabilities above them, for context).',
    segment: 'Show only capabilities that serve any of the chosen segments.',
    entity: 'Show only capabilities that apply to any of the chosen entities.',
    'show': 'Show all imported capabilities, or only those that need a look: possible duplicates, overlaps, blocking problems, new or merging ones.',
    // Reports
    'projects in the report': 'Which projects the report covers: all of them, or one.',
    'endpoint kind': 'Show every endpoint, only REST endpoints, or only async (messaging) endpoints.',
    'payloads to show': 'Objects: the payloads in the object inventory. Structures: requests, responses and messages. All: both.',
    'project on the map': 'The project whose capabilities, endpoints, objects and fields the map shows.',
    'find a capability': 'Type part of a name, code or path to find a capability at any level, L1 to L8. Choose one to open it in the tree and the radial.',
    'find in the library': 'Show only the library items whose name or details contain these words.',
    'filter the first column': 'Show only the field names that contain these words.',
    'only fields with a linked object': 'On: show only fields that hold an object (an OBJECT field, or a list of objects). Off: every field.',
    'find in the guide': 'Show only the sections of the guide that mention these words.',
    'find an imported capability': 'Filter the import by name or code.',
    'parent capability': 'Where this capability sits. None makes it an L1 capability; under an Ln capability it becomes L(n+1). There are 8 levels.',
    'code (optional)': 'An id from your capability model, e.g. PAY.02.03. Must be unique in the project.',

    // Field inventory and output
    'generated files': 'The files of the generated project. Click one to read it.',
    'compare with': 'Pick an earlier snapshot to see what changed since: added (A), modified (M) and deleted (D) files.',
    'diagram': 'The diagram to show.',
  },

  patterns: [
    [/^field \d+ name$/, 'The field name, in lowerCamelCase. It becomes the JSON property and the Java field.'],
    [/^field \d+ type$/, 'The kind of value. OBJECT holds another payload; ARRAY holds a list.'],
    [/^field \d+ object$/, 'The payload this field holds.'],
    [/^field \d+ required$/, 'Ticked: the field must always be present.'],
    [/^parameter \d+ name$/, 'The parameter name. Path parameters must match a {name} in the path.'],
    [/^parameter \d+ type$/, 'The type of the parameter value.'],
    [/^response \d+ status$/, 'The HTTP status code of this response, e.g. 200, 201, 400 or 404.'],
    [/^imported name \d+$/, 'The name the capability gets. Press Enter or leave the field to save.'],
    [/^imported code \d+$/, 'An id from your capability model, e.g. PAY.02.03. It must not clash with a code already in the map when the capability is created.'],
    [/^resolution \d+$/, 'What applying does: create it as a new capability, merge it into an existing one (no second capability is made), or skip it with everything below.'],
    [/^merge target \d+$/, 'The existing capability this one merges into. Its children go below that capability; a missing code or description is filled in.'],
    [/^l\d name$/, 'What this level is called in your capability model, e.g. Domain, Capability or Process.'],
    [/^choose .+/, 'Tick to copy this library item into the project.'],
    [/^find in (projects|endpoint|object|field|all endpoints)/, 'Show only the rows of this table that mention these words, in any column.'],
    [/^(min|max) (length|items)$/, 'A length limit: characters for text, items for a list.'],
  ],
}
