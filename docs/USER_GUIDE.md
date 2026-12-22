# SpecForge user guide

SpecForge lets you design an API once and get everything else from it: an OpenAPI 3.1 and AsyncAPI 3.0
specification, a Spring Boot + Apache Camel project that compiles, and sequence and class diagrams. You
describe the data (fields and objects), the endpoints, the error codes, and the steps each endpoint runs
(processing rules). SpecForge keeps them consistent and generates the rest.

This guide is task by task. For the technical reference (the model, the generated code, the API) see the
[README](../README.md).

**Contents**

1. [Start SpecForge](#1-start-specforge)
2. [A quick tour](#2-a-quick-tour), and [help on every screen](#help-on-every-screen)
3. [Create a project](#3-create-a-project)
4. [Build the field inventory](#4-build-the-field-inventory)
5. [Build objects and structures](#5-build-objects-and-structures)
6. [Create endpoints](#6-create-endpoints)
7. [Add processing rules](#7-add-processing-rules)
8. [Map capabilities](#8-map-capabilities)
9. [Manage error codes](#9-manage-error-codes)
10. [Check the API spec](#10-check-the-api-spec)
11. [Generate code](#11-generate-code)
12. [Diagrams](#12-diagrams)
13. [Compare with earlier output](#13-compare-with-earlier-output)
14. [Import and export](#14-import-and-export)
15. [Reports](#15-reports)
16. [Capability map](#16-capability-map)
17. [Reference: expressions](#17-reference-expressions)
18. [Reference: rule types](#18-reference-rule-types)
19. [Tips and troubleshooting](#19-tips-and-troubleshooting)
20. [Sign-in, roles and approval](#20-sign-in-roles-and-approval)
21. [Versions](#21-versions)
22. [Database design](#22-database-design)

---

## 1. Start SpecForge

You need Java 21, Maven 3.9+ and Node 22+.

```bash
cd backend && mvn spring-boot:run          # the API, on http://localhost:8080
cd frontend && npm install && npm run dev  # the app, on http://localhost:5173
```

Open **http://localhost:5173**. Projects are saved in a local database file (`backend/data/`), so they
survive restarts. To use PostgreSQL instead, run `docker compose up -d` and start the backend with
`-Dspring-boot.run.profiles=postgres`. On a shared server SpecForge keeps its data in PostgreSQL, and can copy an
existing H2 install's data there. The README's "PostgreSQL" section explains how.

**Signing in.** SpecForge asks everyone to sign in. On the very first start it makes one account, **admin**,
and writes its password to the log and to `data/initial-admin-password.txt`. Sign in with it, choose your own
password, then add people under **Administration**. People can also sign in with Bitbucket, if that is
turned on. See [section 20](#20-sign-in-roles-and-approval).

## 2. A quick tour

- **Home** (click **SpecForge** at the top left): pick a project, then a quick-access card opens its
  **Capabilities**, **Endpoints**, **Object inventory** or **Field inventory**. Each card shows how much the
  project holds. Home opens on the project you last had open.
- **Top bar:** four areas, each a short menu. The area you are in is underlined.

  | Area | What it holds |
  |---|---|
  | **Design** | your projects (choose one to open it), **All projects**, the **Canonical object selector**, and **New project** |
  | **Discover** | what your current repositories define: **Repositories**, scan history, discovered objects and fields, similarity, duplicates and the review workbench (see [Repository intelligence](#23-repository-intelligence)) |
  | **Shared Library** | the library's field inventory, object inventory and error codes, and every **canonical field and object** with its status, their domains, versions and approval queue (see [The shared library](#the-shared-library)) |
  | **Insights** | the **Dashboard**, the **Capability map** (see [Capability map](#16-capability-map)), **Reports** (see [Reports](#15-reports)), lineage and impact analysis |

  On the right: **Changes** (with four-eyes approval), **Help** (?) and your account, which holds
  **Administration**. Discover and the lineage pages show only to people who may view repository intelligence.
- **Project actions:** under the project's name, at the top of its left menu:
  - **Preview**, which opens the generated spec, code or diagrams beside the editor;
  - **Generate**, which downloads specs, code or diagrams as a zip.
- **Left menu, at the top:** full pages for the project.

  | Page | What it is for |
  |---|---|
  | **Overview & settings** | name, base Java package, version, implementation style, export, delete |
  | **Capabilities** | your functional capability model (L1 to L8) and the APIs that realise each capability |
  | **Field inventory** | reusable plain fields (ids, amounts, currencies, e-mails…) |
  | **Object inventory** | reusable objects built from fields (Money, Address, Customer…) |
  | **Error codes** | every error the API can answer with, and where each is used |
  | **API spec** | the generated OpenAPI and AsyncAPI documents, with their validation problems |
  | **Generated code** | the generated Spring Boot project, file by file |
  | **Diagrams** | sequence and class diagrams, in Mermaid or PlantUML |

- **Left menu, below:** the **endpoints**, grouped by tag or channel, and the **payloads**, split into
  inventory objects and structures. Each item's **⋮** menu has **Duplicate** and **Delete**.
- **Saving:** each editor has **Save** and **Discard**. Unsaved changes are flagged, and SpecForge asks
  before you leave a page with unsaved edits. Validation errors appear next to the field they are about,
  and in a list at the top.

### Help on every screen

- **The ? next to each screen's title:**
  - hover over it for a one-line description of the screen;
  - click it for a panel explaining what the screen is, what you can do there, and tips.
- **User guide:** **Help** (?) → **User guide** in the top bar opens this guide inside the app, in a new tab,
  with contents and search. The guide references in each help panel are links that open it at that section.
- **Field tips:** hover over any field, or tab into it, to see what it is for. For example, hovering over
  **Pattern (regex)** explains that the whole value must match the expression. **Help** (?) → **Field tips** in
  the top bar turns them off and on, and your choice is remembered in this browser.
- **Light or dark colours:** **Help** (?) → **Colours** offers **Light (Linen & Leaf)**, the default, **Dark**, and
  **Match this computer**, which follows your computer's light or dark setting. Your choice is remembered in this
  browser.

## 3. Create a project

**Design** → **New project** (top bar) offers three ways in:

- **Empty project…:** give a name, a base Java package (e.g. `com.acme.payments`), a version, and the
  default implementation style (see [Implementation styles](#implementation-styles)).
- **Copy of the Order Service sample:** a complete example with REST and Kafka endpoints, rules, error codes
  and inventories. It's a good place to look around.
- **Import from files…:** start from an OpenAPI or AsyncAPI file, or from a SpecForge project export (see
  [Import and export](#14-import-and-export)). The SGQR PayNow example is in
  `examples/sgqr-paynow-payments.specbuilder.json`.

Settings live under **Overview & settings**. **Allow circular references** lets payloads refer to each
other in a loop (e.g. a `Category` with child `Category` items). It is off by default, because a loop is
usually a mistake.

## 4. Build the field inventory

Most APIs repeat the same fields: `id`, `amount`, `currency`, `createdAt`, `email`. Define each once in
the **Field inventory**, with its constraints and error codes, and copy it wherever you need it.

1. Open **Field inventory** and choose **New field**.
2. Give the field a **name** (lowerCamelCase) and a **type**:
   - `STRING`, `INTEGER`, `LONG`, `NUMBER`, `DECIMAL`, `BOOLEAN`, `DATE`, `DATE_TIME`, `UUID`;
   - or `ARRAY` of one of those.

   Objects can't be added here; they belong in the object inventory.
3. Tick **Required** if the field must always be present.
4. Add constraints, whichever apply to the type:
   - **description**, **example** and **format** (e.g. `email`);
   - **min/max length**, or the item count for an array;
   - **minimum/maximum**;
   - a **pattern** (a regular expression);
   - **allowed values**;
   - **error codes**.
5. **Add to inventory.**

Other ways to fill the inventory:

- **From a payload:** in the payload editor, each plain field has a **bookmark** button that saves it to the
  field inventory. The bookmark is filled in when the inventory already has that name.
- **Duplicate** an entry and change the copy.

The **Payload fields with this name** column shows where a field with the same name is used. Deleting an
inventory entry never changes payloads.

## 5. Build objects and structures

Payloads are the shapes of your data. There are two kinds:

- **Inventory objects:** reusable building blocks such as `Money {value, currency}` or `Address`. They
  appear in the object inventory panel, ready to drag in.
- **Structures:** the request, response and message bodies, built from fields and objects.

**Create a payload.** Use **+** next to **Payloads** in the left menu, or **New object** on the Object
inventory page. In the payload editor:

1. Set the **name** (UpperCamelCase). Renaming updates every reference automatically.
2. Choose **Inventory object** or **Structure**.
3. Add fields:
   - **From the field inventory panel** (right): drag a field onto the **Fields** list, or click its **+**.
     You get a copy with all its constraints and error codes. If the name is already taken, the copy gets a
     number (`currency2`). Rename it if you like.
   - **From the object inventory panel:** drag an object onto the field list to add a field of that type,
     named after the object (`money`).
   - **Add field** for a new field typed by hand. For an object field choose type `OBJECT` and pick the
     object; for a list choose `ARRAY` and an item type.
4. Open a field's **constraints** (the tune icon) for limits, pattern, allowed values, description,
   example, format and **error codes**. The number on the icon counts what is set.
5. Reorder fields with the arrows, and add a **JSON example** at the bottom; it goes into the specs.
6. **Save.**

**Used by** at the top lists every place the payload is used. A payload in use can't be deleted: SpecForge
lists the uses so you can change them first. On the Object inventory page you can also move a payload
between the inventory and the structures.

### The shared library

The **Shared Library** (top bar) holds one field inventory, object inventory and set of error codes for every
project, and lists every canonical field and object (see [Canonical definitions in the library](#canonical-definitions-in-the-library)). It works like a project's inventories, with the same editors, checks and duplicate checks, but it has
no endpoints and generates nothing. Its **Library overview** shows what it holds.

- **Use library items in a project:** on the project's **Field inventory**, **Object inventory** or **Error
  codes** page, choose **Add from library…**, tick what you need, and choose **Copy into the project**.
  - An object brings the objects it holds and the error codes its fields use.
  - Items the project already has, with the same name and content, are reused, not copied twice.
  - A different item with the same name is copied under a numbered name (`Money2`), and the result says so.
- **The copies are the project's own:** change them freely. Changing the library never changes a project, so a
  project's specs and code only change when you change the project.
- **Add a project's item to the library:** its **Add to library** button (a book with a +). Items linked to the
  library show a **Library** tag.
- **Where each item is used:** in the library, each item says **Used in N projects** (hover for their names).
- **Deleting** a library item leaves the projects' copies alone; they just lose their **Library** tag.

#### Canonical definitions in the library

The **Shared Library** menu also lists the canonical registry: **Canonical fields**, **Canonical objects**, **Business
domains**, **Versions** and the **Approval queue**. Every canonical definition is listed with its status (draft,
waiting for approval, approved, superseded). They are read from the registry, not copied into the library, so
there is only ever one definition, and approved versions never change.

- **Add from library…** in a project has two more tabs, **Canonical objects** and **Canonical fields**. Only
  definitions with an approved version can be chosen; the others are listed, greyed out, with the reason.
- **A canonical object** is copied with every object it needs, at their approved versions, as described in
  [Using canonical objects in a specification](#the-canonical-registry).
- **A canonical field** is copied into the project's field inventory at its approved version. Its entry shows a
  **Canonical v1** tag; the tag also says when the project changed the entry since (**changed**) and when a newer
  version was approved (**v2 available**). Its menu opens the canonical field, **Update to v2** (which says when it
  would replace the project's changes), or **Unlink** (the entry stays, as the project's own).
- A project field of the same name that isn't a copy of the canonical field is never taken for it: the copy is
  refused until you rename or remove the project's field. The same name doesn't always mean the same field.
- A canonical field's **Used in** tab lists the projects that hold a copy. Exports and working copies keep the link,
  and a live project under four-eyes approval takes canonical fields through a change, like any other edit.
- Seeing the canonical definitions needs only permission to view projects. Their mappings to discovered fields and
  objects, lineage and impact show repository content, so they need permission to view repository intelligence.

The library was first filled from your projects' own inventories. The same item in several projects became one
library item, and different items with the same name were kept apart under numbered names. The **Library
overview** says what happened.

### Duplicate checks

SpecForge stops you making the same thing twice:

- **Refused outright:** names that differ only in letter case, spaces, `_` or `-`, for objects, inventory
  fields and the steps of an endpoint (`customerId` and `customer_id`). The same goes for error codes that
  differ only in `-`, `_` or `.` (`PAY-001` and `PAY_001`).
- **Look-alikes, which ask first:** a **Possible duplicate** window lists what the new or changed item looks
  like, and offers **Go back and change it** or **Save anyway**.
  - **Objects** with exactly the same fields as another object (order and letter case aside), including
    **Duplicate** on an object.
  - **Inventory fields** with the same type and checks as another, under a different name. Plain fields with
    no checks aren't compared.
  - **Processing rules** that do exactly what another step of the same endpoint does: same type, settings and
    condition.
  - **Error codes** whose message another code already has (letter case, spacing and closing punctuation
    aside).

  You're only asked when the content is new or changed: renaming something you already saved anyway doesn't
  ask again. Imports and copies from the library aren't asked.

## 6. Create endpoints

The **Endpoints** page (left menu, or the **Endpoints** card on Home) lists all the project's endpoints: route
or channel, bodies, responses, rule count and capabilities. Sort, filter by REST or async, find, or download as
CSV; click a name to open it, or choose **New endpoint**.

Choose **+** next to **Endpoints**. An endpoint is either **REST** (an HTTP operation) or **async** (a
message sent to or received from a channel). The endpoint editor has five tabs.

**Definition**
- **Name:** the operation id, e.g. `createOrder`.
- **Summary**, **description** and **tags.** The first tag groups the endpoint in the menu and in the
  generated code.
- **REST:** method and path (e.g. `POST /orders/{orderId}/items`). Path parameters are created from the
  `{name}`s when you leave the path field.
- **Async:** channel (topic or queue), **SEND** or **RECEIVE**, and protocol (Kafka, JMS or AMQP).
- **Switching kind:** you can switch between REST and async; the request body becomes the message and
  back.

**Request / Response**
- **REST:** path, query and header parameters; the request body; one response per status code, each with
  an optional body; and security schemes.
- **Async:** the message payload and its headers.
- **Inventory panel:** drag an object from it onto the request body, a response or the message to use it
  there. While you drag, each drop zone says what dropping does.

**Processing rules:** see the [next section](#7-add-processing-rules).

**Implementation**
- Chooses how the endpoint is generated; see [Implementation styles](#implementation-styles).
- Shows, rule by rule, what each rule turns into in that style.

**Diagrams:** this endpoint's sequence diagram and class diagram.

### Application and repository

When you create an endpoint (**New endpoint**), and later on its **Definition** tab, two drop-downs say who owns
it:

- **Application**: the application it belongs to, e.g. *Payments Hub*;
- **Repository**: the repository its code lives in, e.g. *payments/card-api*.

Each is optional: choose **None** to leave it empty.

- The choices come from lists that admins keep under **Administration → Applications and repositories**. This
  needs the permission **Manage applications and repositories**, which is separate from the one for channels,
  segments and entities. There, admins can:
  - add a value, with an optional description;
  - change a code: the new code is changed on every endpoint that has it;
  - reorder values;
  - retire a value: endpoints keep it, but it can't be chosen any more;
  - delete a value: only if no endpoint uses it;
  - give an application or repository an **Error code prefix**, put in front of its APIs' error codes (see
    [Manage error codes](#9-manage-error-codes)).
- **A repository can belong to an application.** In **Administration → Applications and repositories**, set each
  repository's **Application**, when adding it or later. Then, on an endpoint:
  - choosing an application offers its repositories, plus those of no application;
  - choosing a repository of an application sets that application;
  - changing the application clears a repository of another one.

  SpecForge refuses an endpoint whose repository belongs to a different application. Renaming an application
  keeps its repositories with it. An application that still has repositories can't be deleted.
- **Endpoints** (the list) has Application and Repository columns, which you can sort, filter and download.
- They are part of the project export, and copying an endpoint keeps them.

### Dependencies and the bundle

The endpoint's **Dependencies** tab resolves everything the endpoint needs, so you can see it in one place
and take it with you:

- **Objects.** The request and response objects, every object inside them, and the objects its steps use.
  Each object says why the endpoint needs it: *request body*, *response 201*, *inside Order (items)*,
  *step 'Enrich customer' (answer of customer-service)*. Objects that come from the shared library are marked.
- **Error codes.** The codes linked to those objects' fields and to its steps, with their status.
- **Services it calls.** Each Enrich step: the service, the call, the API it is linked to, and the objects it
  sends and gets back (see [Enrich from another API](#enrich-from-another-api)).
- **Libraries of its code.** Every library its generated code needs, and why.
- **Things to check.** What is missing: a POST without a request object, no success response, an Enrich step
  without a response object, or error codes whose status the responses don't list. Each comes with a button
  that opens the tab where it is fixed. **Add the responses** adds the missing error responses for you,
  described by the codes. Save your own changes to the endpoint first.

**Download with dependencies** downloads a zip of this endpoint alone, with everything it depends on:

| In the zip | What it is |
|---|---|
| `README.md` | The list above, in plain text |
| `spec/` | The OpenAPI (or AsyncAPI) description of this endpoint only |
| `schemas/` | One JSON Schema per object, complete on its own: the objects inside it are in its `$defs` |
| `dependencies.json` | The same list, for tools |
| `code/<name>/` | A Spring Boot project with this endpoint's code only (untick **Include code** to leave it out) |

The code is left out while generating it has errors; the README says so.

### Implementation styles

| Style | Generated as | Use it when |
|---|---|---|
| **Implementation class** | a Spring service method, with one private method per rule | the logic is mostly checks and calls, and the team prefers plain Java |
| **Processing route** | an Apache Camel route, with one EIP step per rule | you want integration patterns: content-based routing, split/aggregate, retries, dead letters |

The project sets the default, and each endpoint can override it.

## 7. Add processing rules

Rules are the steps an endpoint runs, in order. Open the endpoint's **Processing rules** tab and choose
**Add rule**.

1. Pick the **type** (see [Rule types](#18-reference-rule-types)) and give the rule a **name** such as
   "Check the balance".
2. Optionally set a **condition**, e.g. `amount.value > 3000`. The rule then runs only when the condition is
   true.
3. Fill in the type's settings. A **Validate** rule, for example, has a list of checks: the field, the kind
   of check (required, pattern, min…), the value, and an optional message and error code.
4. Optionally pick the **error codes of this step**.
5. **Save.**

The tab shows the chain as cards you can drag to reorder (or use ↑/↓), a numbered **plain-English summary**
of what the endpoint does, and **warnings**. A warning means, for example, a field that doesn't exist or a
text value compared with a number. Warnings don't stop you saving, but code generation waits until they are
fixed.

Field paths use dots for nested objects and `[]` for list items: `payer.accountId`, `items[].quantity`.
A single name can also be one of the endpoint's parameters, such as `orderId`.

### Enrich from another API

An **Enrich** step calls another service and stores its answer in a field of the current object. You can
describe the call yourself (method, URL, response object), or pick **API being called**: one of this
project's REST APIs, such as `lookupCustomer — POST /customers/lookup`. The step then uses that API's:

- method and path (give a **URL** only to call it somewhere else);
- **request object**: what it sends. The generated code builds it from the current object, field by field by
  name, with a MapStruct mapper. Choose another object to send a different one;
- **response object**: what it gets back, ready to store in a field.

The link follows the API: change its path or objects, and the step's generated code follows. If the API is
deleted, the step shows an error until you pick another one or give a URL.

For a POST, PUT or PATCH that isn't linked, choose **Request object (sent)** to send a different object than
the current one; leave it empty to send the current object as it is.

## 8. Map capabilities

A **functional capability** is something the business does: "Payments", "Card payments", "Issue a
refund". The **Capabilities** page holds your capability model as a tree of up to eight levels. **L1** is
the broadest level, such as a business domain, and **L8** the most detailed, such as a task. You can also
link each capability to the APIs (endpoints) that realise it.

**Build the tree**
1. Open **Capabilities** and choose **New L1 capability**. Give it a **name**, and optionally a **code**
   from your capability model (e.g. `PAY.02`) and a **description**.
2. Select it in the **Capability map** on the left, and choose **Add L2 capability**. Repeat at each level,
   down to L8.
3. To rearrange the tree:
   - **Edit** a capability and change its **parent capability** to move it. Everything below it moves too,
     and the levels adjust.
   - Use the arrows to reorder capabilities at the same level.
   - **Delete** removes a capability and everything below it. The APIs stay.
4. **Level names:** call the eight levels what your organisation calls them. The defaults are Business
   domain, Capability area, Capability, Sub-capability, Function, Process, Activity and Task.

**Link the APIs.** Either:
- select a capability and choose **Link APIs…**, then tick the APIs that realise it; or
- open an API's **Definition** tab and pick its **Linked capabilities**. This saves straight away.

**The API inventory at each level.** Select any capability to see its **API inventory**: the APIs linked to
it, plus every API linked to a capability below it. An L1 capability therefore lists everything that serves
that domain. Each row says where the API is linked: **this capability**, or a chip such as "L3 Capture".
Click the chip to go there.

**Find gaps:**
- the **Overview** at the top of the map lists the APIs that are **not mapped** to any capability yet;
- a capability with **0** APIs is something the business does that no API supports yet.

Capabilities, their links and the level names are part of the project export, so they travel with the
project.

### Classify capabilities: channel, segment and entity

Every capability, at any level from L1 to L8, can say where it applies:

| Field | What it says | Starting values |
|---|---|---|
| **Channel** | the channels that offer it | PIB, TMRW, PBW, WSM, DBB, IDB |
| **Segment** | the customer segments it serves | M – Business Banking Non Bor, N – Business Banking, P – PFS Mass, Q – Multi-national Corporation, T – PFS Wealth Banking, Z – Business Banking SE Collection, E – Private Banking, B – Corporate Banking, C – Commercial Banking, J – Privilege Banking, K – Financial Institution |
| **Entity** | the legal entities it applies to | SG – Singapore, MY – Malaysia, TH – Thailand, ID – Indonesia, VN – Vietnam |

- Pick **several values** of each in the capability's **Edit** dialog. Each is optional. The selected capability shows its values under its description.
- **Show capabilities for** (above the map) filters the tree by channel, segment and entity. A capability is
  shown when it has at least one of the chosen values of each field you filter on. The capabilities above it are
  shown too, for context.
- The lists are kept by admins: **Administration → Channel, segment, entity**. Admins can:
  - **add** a value;
  - **change** a code or description: a new code is changed on every capability that has it;
  - **reorder** values;
  - **retire** a value: capabilities keep it, marked *retired*, but it can't be picked any more;
  - **delete** a value: only if no capability uses it.
- The values are part of the project export (`channels`, `segments`, `entities` on each capability).

### Import capabilities from Excel, CSV or JSON

If your organisation already keeps its capability model in a spreadsheet or another tool, import it instead
of typing it in. Nothing in the map changes until you apply the import.

1. On **Capabilities**, choose **Import…** and pick the file. You can use:
   - **Excel** (`.xlsx`): the first sheet with capability columns is read;
   - **CSV** or **TSV**;
   - **JSON**.

   Older `.xls` workbooks must be saved as `.xlsx` first. The dialog has CSV and JSON templates.
2. Use one of these layouts. SpecForge recognises it from the header row:

   | Layout | Columns |
   |---|---|
   | **Level columns** | **L1**, **L2** … **L8**, one row per capability. A blank cell takes the value from the row above, as with merged cells. Optionally **L2 code**, **L2 description** and so on. |
   | **Parent column** | **Name** and **Parent** (the parent's code or name) |
   | **Level column** | **Name** and **Level** (1–8 or L1–L8), in outline order |
   | **JSON tree** | `name`, `code`, `description`, `apis`, `children`. A SpecForge project export works too. |

   In every layout, **Code**, **Description** and **APIs** columns are optional. **APIs** lists endpoint
   names, separated by commas, to link to the capability. **Channel**, **Segment** and **Entity** columns (or
   `channels`, `segments`, `entities` in JSON) are optional too. Separate several values with commas or
   semicolons, e.g. `PIB; TMRW`. In the level-columns layout they belong to the deepest capability of the row. A
   value that isn't in the lists blocks applying: remove it, or ask an admin to add it. When merging, the
   existing capability keeps its values and gains the file's.
3. The file opens as a **draft**. Drafts are saved, so you can leave and reopen them from the Capabilities
   overview. On the left is the imported tree; on the right, your existing map. Each imported capability is
   compared with the map:

   | Shown as | Means |
   |---|---|
   | **in the map** | the same capability is already at the same place; it is set to merge into it |
   | **possible duplicate** | a very similar name, or the same code, elsewhere in the map; or the same capability twice in the file |
   | **overlap** | one name contains the other, the descriptions are much alike, or an API in the row is already linked to another capability |
   | **blocks applying** | it would be deeper than L8, its code is already used by another capability, or its merge target no longer exists |

   Select a row to highlight, in your map, the capabilities it was compared with. The filters show only
   duplicates, overlaps, blocking problems, or new or merging capabilities.
4. Decide what happens to each capability:
   - **Create as new**;
   - **Merge into an existing one**: no second capability is made, and its children go below the existing
     one. **Merge** on a finding does this in one click.
   - **Skip**: the capability and everything below it are left out.

   You can also:
   - edit names and codes in place;
   - edit the details (description and APIs), move a capability, add one, or remove one;
   - choose **Import under** to place the whole import below an existing capability;
   - use **Merge the … already in the map**, which handles every exact match at once.
5. Choose **Apply import**. Merging fills in a missing code or description on the existing capability and
   links the APIs; it never renames or moves it. The draft then shows what was created, merged, skipped and
   linked. **Discard** deletes a draft without changing the map.

## 9. Manage error codes

The **Error codes** page is the inventory of every error your API can answer with.

**Create a code**
1. Choose **New error code**.
2. Enter a **code** in upper case, e.g. `PAY-001` or `SGQR-3003`.
3. Choose a **category**. Each has a default HTTP status:

   | Category | Default status |
   |---|---|
   | Validation | 400 |
   | Business | 422 |
   | Not found | 404 |
   | Conflict | 409 |
   | Security | 403 |
   | Downstream | 503 |
   | Timeout | 504 |
   | Persistence, Messaging, Technical | 500 |

4. Override the **HTTP status** only if the default doesn't fit.
5. Write the **message** callers see, and optionally a **description**: when it happens and what the
   caller can do.

**Link codes to fields and rules**
- **From the code:** **Link** opens a dialog where you add payload fields (payload → field) and rules
  (endpoint → rule). It opens straight after you create a code.
- **From the field:** use the **Error codes** picker in the field's constraints.
- **From the rule:** use **Error codes of this step**. Each Validate check can also pick its own code.
- **Creating on the spot:** every picker has **New error code…**.

**Which code a failed check uses:** the check's own code, else the first code on the field it checks, else
the rule's first code.

**Finding and removing codes**
- Search the page, or filter it by category. Each row shows the code's status, its message and every place
  it is linked.
- Deleting a code removes it from every field, rule and check.

The codes appear in the specs as `x-error-codes`, and in the generated code as an `ErrorCatalog` and in
every error response: `{"status": 422, "detail": "Insufficient funds", "code": "PAY-010"}`.

**Error code names: Application code + Repository + Error code**

Each API answers with its codes named after where it belongs: its application's error code prefix, its repository's,
then the code, e.g. `PAY-SGQR-E1001`.

- Admins set the prefixes under **Administration → Applications and repositories**: an **Error code prefix** for each
  application and repository, 2 to 10 letters or digits starting with a letter (`PAY`, `SGQR`), different for each.
- The code itself is kept once (`E1001`). The same field rule then has a full code in each API: `PAY-SGQR-E1001`
  in a payments API, `CRM-CUST-E1001` in a CRM API.
- An API with no application or repository, or whose application or repository has no prefix, answers with what it
  has (only the code, if neither). The mapping page lists such APIs.

**An error code for each basic rule of a field**

In a field's constraints (in the field inventory, or on an object's field), **Error code for each rule** has a code
for each basic rule the field has: **Required**, **Too short**, **Too long**, **Pattern**, **Below minimum**,
**Above maximum**, **Not an allowed value** and **Format**.

- These codes apply wherever the field is used: in every object and every API that has it.
- **Propose codes** makes one for each rule that has none, numbered after the project's validation codes
  (`SGQR-1007` after `SGQR-1006`; `E1001` in a project with none), with a message such as *customerId is required*.
  A code with the same message is reused rather than made twice.
- Taking a rule off the field (no maximum length any more) drops its code.
- Other rules, and the codes they fail with, belong in the API's processing rules: a Validate rule's checks, or codes
  on any step.
- In the generated code, each rule's annotation carries its code (`@NotNull(message = "E1001")`). A failure answers
  with the API's full code and the code's message.

**Error code mapping** (left menu) lists every code each API can answer with, as a full code, and why:

- a field rule (which object, field and rule), a code on a field, a processing rule, or a Validate check;
- filter by API, by source, or by text, and download the table as CSV;
- a warning lists the APIs whose codes have no prefix, or only part of one, and why.

The specs show the full code on each operation (`x-error-codes`, with `baseCode`) and each field's rule codes on its
schema (`x-validation-errors`).

### Text in other languages

Everything is written in English first. Error messages, field labels and descriptions, and Validate check messages
can also be given in **Thai**, **Bahasa Indonesia**, **Malay**, **Chinese (Simplified)** and **Vietnamese**.

- **Error codes:** **In other languages**, in the code's dialog, has the message and description for each language.
- **Fields:** a field has a **Label**, a display name beside its name in code ("Customer number" for `customerId`).
  **Label and description in other languages**, in the field's constraints, has both for each language. This works
  in the field inventory and on an object's field.
- **Validate checks:** a check with its own message has **Message in other languages**.
- Each shows how many of the five languages are done, e.g. *3 of 5 languages*. A language left empty falls back to
  English.
- Translations are typed in by people. SpecForge never sends text to a translation service.
- **In the specs:** a field's label is its schema's `title`, and `x-translations` holds its label and description in
  each language. Each error code's entry in `x-error-codes` has `messages`, its message in each language.
- **In the generated code:** each error answers in the caller's language, from the `Accept-Language` header: the exact
  language (`zh-CN`), else the same language in any country (`th-TH` gets Thai), else English.
- Exports, imports, working copies and the shared library keep the translations.

## 10. Check the API spec

**API spec** (left menu) shows the generated **OpenAPI 3.1** (REST endpoints) and **AsyncAPI 3.0** (async
endpoints) as YAML or JSON. **Preview → Spec** shows the same beside the editor, scrolled to the endpoint you
are editing.

**What it reflects:** the saved project. It refreshes after every save.

**Problems:** they are listed under the document. Each spec is checked against the official JSON Schema of
the spec, with swagger-parser (OpenAPI), and by resolving every `$ref`.

**Download:** **Generate → Spec** downloads both documents as a zip.

## 11. Generate code

**Generated code** (left menu, or **Preview → Code**) shows the generated Maven project file by file,
opened at the endpoint you are editing. **Generate → Code** downloads it as a zip once nothing blocks it.
Generation is blocked while a rule chain has warnings or the generator finds a problem, and the page lists
what to fix.

The project targets Spring Boot 4 and Apache Camel 4 with Java 21. It builds, passes its own tests and
starts as is (`mvn verify`), and each file imports only what it uses. It contains:

- value classes (one per payload) with Bean Validation;
- controllers, and service interfaces and implementations, or Camel routes;
- Kafka/JMS/RabbitMQ listeners and a publisher;
- JPA entities and repositories for the Persist rules;
- REST clients for the Enrich rules;
- MapStruct mappers;
- an error handler that returns problem responses carrying your error codes.

A `README` in the zip lists the TODOs left for you, such as the business logic behind a CUSTOM check, and
real URLs and credentials.

**Libraries.** **Libraries…** at the top of Generated code lists every library in the generated `pom.xml`,
and why it is there. Jakarta Validation, for example, comes with `spring-boot-starter-validation`. You can
add more to every build of the project:

| Library | What it adds |
|---|---|
| **Cache downstream lookups** | Caffeine: the GET calls of Enrich steps are cached for 10 minutes, so the same record isn't fetched twice |
| **JsonPath** | Read values out of JSON answers by path (`$.customer.tier`) |
| **MapStruct** | Mapping between objects (added anyway when a step needs it) |
| **Resilience4j retry** | Retries with back-off (added anyway when an Error handling step retries) |
| **Actuator** | `/actuator/health` and `/actuator/info` |
| **OpenAPI UI** | The running service describes itself at `/v3/api-docs`, with Swagger UI at `/swagger-ui.html` |

Add any other library by its Maven coordinates, one per line: `group:artifact` for one Spring Boot manages,
`group:artifact:version` otherwise, with `:runtime`, `:provided` or `:test` for a scope. A library the
design already brings in isn't added twice. The libraries are part of the project export, and a change to
them goes through approval like any other setting.

**Value classes your way.** In **Overview & settings**, **Generated value classes** sets how the class made for
each payload looks:

| Setting | Default | Example |
|---|---|---|
| **Class name suffix** | none | `VO` makes `Order` into `OrderVO`, and every reference to it follows |
| **Package** | `dto` | `vo` puts them in `com.acme.shop.vo` |
| **Written as** | classes with getters and setters | **Java records**: immutable, with a `withX(...)` copy method per field |

With records, the rest of the generated code follows: services and routes read fields with `amount()`, steps
that store something in a field (an enrichment result, a loaded record) keep a changed copy, and stores build
records from their entities. The API spec is about the API, so it keeps the payload names. The example above
the settings shows what you'll get.

## 12. Diagrams

**Diagrams** draws, for every endpoint, a **sequence diagram** (the steps, branches, retries and every error
exit) and a **class diagram**, plus an overview.

- **Notation:** switch between **Mermaid** and **PlantUML**, and between the drawing and its source.
- **View:** zoom, or fit to the page width.
- **Export:** one diagram as `.mmd`, `.puml`, `.svg` or `.png`.
- **Generate → Diagrams:** downloads all of them in both notations.

The diagrams use the same names as the generated code, so they match it.

### Flows: one sequence diagram across several APIs

An endpoint's sequence diagram shows one API. A **flow** shows a whole journey across APIs. For example, the
QR payment journey:

1. the merchant issues an SGQR code;
2. the customer's app reads it and pays;
3. FAST settles the payment;
4. the merchant is told;
5. the app shows the receipt.

Open **Flows** in the project menu.

1. **From a capability…** makes a flow with every API linked to a capability or below it. For example,
   *Merchant QR payments* gives all the QR APIs. The order:
   - capability by capability, as in the map;
   - within each capability: changes first, then messages received and sent, then reads;
   - a message an API publishes comes right after that API.

   **New empty flow** starts from scratch.
2. **Put the steps in order** with the arrows, and add or remove APIs.
3. **Say who calls each API**: Merchant, Customer app, FAST and so on.
   - For a message the service sends, name who receives it.
   - For a message it receives from outside, name who sends it.
   - Left empty, these are Client, Subscribers and Publisher.
   - A **note** appears on the diagram at that step.
4. **Detail:**
   - **Every step of each API**: its checks, lookups, saves, retries and error exits;
   - **Calls between parties only**: a one-page overview.
5. **Save.** The diagram below updates.

The APIs are linked in the diagram. A message that one API publishes goes to the broker once. A later step that
sends or receives the same channel takes it from there. Each step is a shaded band, numbered and named after
its API.

Flow diagrams are listed with the others under **Diagrams** ("Flows across APIs") and included in **Generate →
Diagrams**, in Mermaid and PlantUML. Flows are part of the project: they travel in the export, appear in
**Compare with earlier output**, and go through approval like any other change. Deleting an API removes it from
the flows that use it.

The **SGQR PayNow Payments** example (`examples/sgqr-paynow-payments.specbuilder.json`) comes with two flows:
- **QR payment journey**: every step;
- **QR payment journey (overview)**: calls between parties only.

## 13. Compare with earlier output

Every download of the code or spec zip saves a **snapshot**, and **Save snapshot** saves one on demand. The
last 10 of each kind are kept.

1. In **Preview → Code**, or in the OpenAPI or AsyncAPI tab, choose **Compare with…** and pick a snapshot.
2. Read the summary, e.g. "3 changed, 1 added, 0 removed".
3. In the file tree, files are marked **A** (added), **M** (modified) or **D** (deleted). You can show
   changed files only.
4. Open a changed file to see a side-by-side diff.

Use it to see exactly what a design change does to the code before you hand it to developers.

## 14. Import and export

**Export:** **Overview & settings → Export project (JSON)** saves the whole project as readable JSON:
settings, inventories, payloads, endpoints, rules, error codes and capabilities. Everything is referred to by name, so
the file can go in Git, be reviewed in a pull request, and be imported anywhere.

**Import:** **New project → Import from files…** accepts:

- **A SpecForge project export.**
- **OpenAPI 3.0/3.1 and AsyncAPI 2.x/3.0 files**, in YAML or JSON. Several files can become one project,
  for example an OpenAPI file and an AsyncAPI file.
  - Schemas become payloads.
  - Operations become endpoints.
  - SpecForge's own `x-error-codes` come back as linked error codes.
  - Anything that can't be held exactly is simplified and listed as a warning, for example `oneOf`, maps,
    cookie parameters, and status ranges like `4XX`.

An import either succeeds completely or creates nothing. Each error names the part of the file it is about.

## 15. Reports

**Insights** → **Reports** in the top bar opens four reports, one per tab. They read the saved projects as they are now and
change nothing.

| Report | Shows |
|---|---|
| **1. Projects** | how many projects there are, and for each: version, base package, default style, the number of endpoints (REST and async), objects, structures, fields, field-inventory entries, rules, error codes and capabilities, how many APIs are mapped to a capability, and when it was created and last changed |
| **2. Endpoints per project** | a count per project (endpoints, REST, async, with rules, mapped to a capability), then every endpoint: method and path or channel, tags, request or message, responses, parameters, rules, implementation style, security and the capabilities it is linked to |
| **3. Objects** | the objects in the object inventory (switch to **Structures** or **All** for the rest): their fields, required fields, the fields holding other objects, the objects they hold, and everything that uses them |
| **4. Fields and linked objects** | first, each object that fields hold, with how many fields hold it and which (e.g. `Order.total`); then every payload field with its type, whether it is required, the object it holds (if any), its constraints and whether the field inventory has it. **Only fields with a linked object** narrows the list |

On every report:

- **Projects in the report** covers all projects, or just one.
- The tiles at the top give the totals.
- Click a column heading to sort by it (again to reverse, a third time to go back to the original order).
- **Find in the table** keeps only the rows that mention what you type.
- **CSV** downloads the rows shown, filtered and sorted, every page, for Excel.
- Project, endpoint and payload names are links: click one to open it in the editor.

Two numbers point to work left to do: **Objects not used** (report 3) and endpoints that are **not mapped** to
a capability (report 2).

## 16. Capability map

**Insights** → **Capability map** in the top bar shows one project's capabilities, endpoints, objects and fields, linked, to
click through in two directions, one per tab. **Project on the map** picks the project; at first it shows the
first project that has capabilities. **Open in the editor** (or the arrow at the top of a column) opens the
item you are on.

- **Capability map** (top down) is a radial view:
  1. The **tree** on the left starts folded into the L1 capabilities. A **+** means an item has children (the
     number beside it says how many): click it to load them into the tree. Opened all the way, the tree goes
     L1 → … → L8 → endpoints → objects and processing rules → fields. **Collapse all** folds it back into the
     L1 capabilities.
  2. **Select** any item in the tree, at any depth, and its radial opens in the panel on the right: the item
     at the centre, with what is linked to it around it. **Find a capability** finds a capability at any
     level (L1 to L8) by name, code or path, and opens it in the tree and the radial.
  3. In the radial, click an L2 capability to make it the centre, with its L3 capabilities around it. Keep
     going down to L8. A capability's endpoints appear around it too; at L8 those are all there is. The tree
     opens to follow you.
  4. Click an **endpoint**: its **objects** (with how it uses each: request body, response 201, message, or a
     rule) and its **processing rules** are around it.
  5. Click an **object** to see all its **fields**. A field that holds another object opens that object. A
     processing rule opens the objects it uses. A plain field, selected in the tree, shows every object it is
     used in.
  6. **Back** steps out one level; **Back to L1** returns to the L1 capability from any level, fields
     included. The trail above the radial jumps to any level in between.

  Filled circles can be clicked; dashed ones (plain fields) are the end of the line. The same items are
  listed under the radial with their full names. Colours and icons show the kind, as in the legend under the
  radial: capabilities from indigo (L1) to cyan (L8), endpoints in green, objects in purple, structures in
  slate, rules in orange and fields in pink. Endpoints not mapped to a capability are listed under the tree.
- **Where used** (bottom up) goes from a field to L1:
  1. every field name, with the number of payloads that have it;
  2. a field opens the **objects it is used in**;
  3. an object opens the **endpoints that use it**, directly or through an object that holds it (e.g.
     `request body, through Order.total`), and the **objects that hold it**;
  4. an endpoint opens the **capabilities it is linked to**, with their path from L1;
  5. a capability opens the one **above it**, and so on up to L1.

  Each click opens a column to the right; clicking an earlier item, or a name in the trail above the columns,
  goes back.

## 17. Reference: expressions

Conditions, branch conditions, mapping expressions and CUSTOM checks share one syntax.

| | |
|---|---|
| Fields | `status`, `customer.email`, or an endpoint parameter such as `orderId` |
| List items | `items[].quantity`, only inside `sum count min max any all` |
| Values | `'text'` (single quotes), `12`, `3.5`, `true`, `false`, `null` |
| Operators | `== != < <= > >=`, `+ - * / %`, `and or not`, `( )` |
| Functions | `now() today() randomUUID() sum() count() min() max() any() all() size() isEmpty() lower() upper() trim() concat() coalesce() oneOf() plusSeconds()` |

Examples:
- `status == 'PAID' and total > 100`
- `sum(items[].quantity * items[].unitPrice)`
- `any(items[].quantity > 10)`
- `oneOf(country, 'NL', 'BE')`
- `plusSeconds(now(), expiresInSeconds)`

A syntax error (such as `=` instead of `==`) blocks the save and shows the position. A field that doesn't
exist shows as a warning instead.

## 18. Reference: rule types

| Type | What it does | Main settings |
|---|---|---|
| **Validate** | Checks the input; the first failing check answers with its error | checks: field, kind (`REQUIRED NOT_BLANK PATTERN MIN MAX MIN_LENGTH MAX_LENGTH CUSTOM`), value, message, error code; failure status |
| **Transform / map** | Turns the current payload into another one, which later steps work on | target payload; mappings (target ← source field or expression); other fields map by name |
| **Enrich** | Calls another service and puts the answer into a field | service; the API being called (one of the project's), or method and URL; request object sent; response object; target field; timeout; enrich or poll-enrich |
| **Conditional route** | Takes one of several branches | branches (name + condition), otherwise |
| **Persist** | Saves, updates, deletes or loads a record | entity, operation, id field, target field (for loading into a field) |
| **Publish event** | Sends a message to Kafka | destination, event payload, key field |
| **Split / aggregate** | Processes each item of a list, then combines the results | list field, parallel, aggregation (collect, sum, count, none) |
| **Error handling** | Retries, falls back, or dead-letters failures of one step or the whole chain | which errors, target rule, retry (attempts, back-off), fallback (error or default response), dead-letter destination |

## 19. Tips and troubleshooting

**Tips**
- **Start from the inventories.** Define the fields first, then the objects built from them, then the
  structures. A change of rule, such as a longer account number, is then made in one place.
- **Give every error case a code.** Callers handle a code much better than a message.
- **Read the plain-English summary** of each rule chain. It is the quickest way to spot a step in the
  wrong place.
- **Export the project to Git** for history and reviews, and compare snapshots to see what a change does
  to the code.

**Troubleshooting**

| Problem | What to do |
|---|---|
| **Generate → Code** is greyed out | Open **Generated code**: it lists what blocks generation, usually rule-chain warnings. |
| "Cannot delete: in use" | The dialog lists every use. Change or remove those first. |
| "This would make payloads refer to each other in a circle" | Remove the loop, or turn on **Allow circular references** in the settings if it is intended. |
| An imported spec lost something | Read the import warnings. They say what was simplified, and why. |
| Diagrams show "Mermaid could not draw" | Switch to PlantUML, or show the source to see the line that failed. |

## 20. Sign-in, roles and approval

### Signing in

The sign-in page offers each way to sign in that the server has turned on:

| Way | Username and password | Set up |
|---|---|---|
| **SpecForge account** | made by an admin under **Administration → Users**; you choose your own password at first sign-in | always on |
| **Bitbucket** | your Bitbucket username, and your password or an HTTP access token (Data Center), or an app password (Cloud) | `specforge.auth.bitbucket.*` |

SpecForge never stores Bitbucket passwords or tokens.

- **First sign-in.** Someone who signs in with Bitbucket for the first time is added as a user with the
  **Viewer** role. An admin then gives them their roles. To set their roles before they first sign in, add them
  under **Users** with "Signs in with" set to Bitbucket.
- **LDAP sign-in has been removed.** People who used to sign in with LDAP are now SpecForge accounts, with
  their roles and history. They have no password yet, and **Users** marks them **No password yet**: edit each
  one to set a password, which they change at their first sign-in. Old `specforge.auth.ldap` settings are
  ignored and can be deleted.
- **SpecForge account passwords** have at least 10 characters, with letters and digits, and don't contain the
  username.
- **Lockout.** After 5 wrong passwords in a row, a SpecForge account is locked for 15 minutes. An admin can
  unlock it sooner with **Unlock**.
- **Your account.** Your name is at the top right. Its menu has **Change password** (SpecForge accounts),
  **Administration** (if your role allows it) and **Sign out**.

### Roles and what they allow

Every action is checked on the server against the features of your roles; the pages hide or lock what you
can't use. A person can have several roles, and has every feature of each.

| Role | Can |
|---|---|
| **Viewer** | view projects, the library, specs, code, diagrams, the capability map and reports; download output |
| **SA Maker** | everything a Viewer can, plus design: make changes in a working copy and submit them for approval |
| **SA Checker** | everything a Viewer can, plus approve or reject changes made by others |
| **Admin** | manage users, roles, channel/segment/entity values, applications and repositories, the audit log and the server logs; and make and check changes |

**Administration → Roles and permissions** is the role matrix: every feature against every role. Tick a box to
give a role a feature, then **Save**. Changes apply at once, even to people already signed in.

- **New role** makes your own role, optionally starting from another role's features.
- The four roles above can't be renamed or deleted, but their features can be changed.
- Editions add features of their own under "Integrations": **Push code to Bitbucket** (the Bitbucket edition) and
  **Run agents** (the Agents edition). The first time an edition starts, SA Maker and Admin get its feature. Pushing
  generated code doesn't change a project's design, so it works on live projects without starting a change.
- SpecForge never lets the last person who can manage users and roles lose that: it refuses the change.

**Administration → Users** links people to roles. There you can:
- add a user;
- reset a password: the person must change it at their next sign-in;
- deactivate a user: they are signed out at once;
- unlock a locked account;
- delete a user.

**Administration → Audit log** lists sign-ins (failed ones too), approvals and administration, with who and when.

### Logs: finding out what went wrong

SpecForge logs what it does, to its console and to `logs/specforge.log` in its data folder. A new file starts at
20 MB, and files are kept for 14 days. Every line names the user and the request, for example `[maya|3f2a9c1b]`. The
log records:

- **Every API call:** method, path, status and how long it took. Changes are always logged; reads only with detailed
  logging.
- **Sign-in and administration:** sign-ins, failed sign-ins and lockouts, sign-outs, password changes, users, roles,
  the admin lists and approvals. This is the audit log, written to the log file too.
- **Every change, audited:** every change made through SpecForge (creating, editing or deleting anything) also gets an
  audit record, **API_CHANGE**: who, when, the call (`PUT /api/projects/…/payloads/…`) and the operation behind it
  (`PayloadController.update`). A change that records its own event (a user created, an approval) isn't recorded
  twice. Reads and refused changes aren't audited. An administrator can turn this off with
  `specforge.audit.all-changes: false`.
- **Slow calls:** any controller or service call that takes a second or more is logged, with its name and time
  (`specforge.trace.slow-ms` changes the threshold).
- **What each feature did:** code and spec downloads, bundles, imports, capability imports, library copies, database
  design, projects created and deleted, and calls to Bitbucket. Passwords, tokens and request bodies are never logged.
- **Errors**, with their stack traces.

When something goes wrong, the message in SpecForge ends with **Reference: 3f2a9c1b**. That is the request's id.

**Administration → Logs** (for roles with **View the server logs**; Admin has it) shows the latest entries, newest
first:

- filter by level (**At least**), by text (**Containing**), or by **Request**, to see everything one request did. Click
  a request id to follow it;
- click a line to see all of it, such as a stack trace;
- **Follow** refreshes every 5 seconds;
- **Logging detail** sets how much is logged, until SpecForge restarts:
  - **Normal:** changes, errors and slow calls;
  - **Detailed:** also every read, more detail, and every controller or service call that failed, with where;
  - **Trace every call:** also each call into every controller and service, nested under the call that made it,
    with its arguments and how long it took. Arguments are shown only as ids, numbers, choices and short names;
    other text by its length, objects by their type. Passwords, tokens, request bodies and file contents are never
    logged. Filter on a request id to follow one request through every service it used. Go back to Normal afterwards:
    tracing writes a lot.
- **Download log file** gives the current file, to send to whoever supports SpecForge.

### Four-eyes approval

A project that is in use is **live**. With four-eyes approval on (the default when people sign in), a live
project changes only through a change that a checker approves:

1. **Start a change.** On a live project, the green strip at the top says it is live; choose **Start a
   change**. You get a **working copy**: a full copy of the project that only you can edit, with the same
   pages as usual. Its blue strip shows which change it belongs to.
2. **Edit the working copy** as you would the project. Nobody else sees these edits on the live project yet.
3. **Submit it** from the change (**Review and submit** on the strip, or **Changes** in the toolbar). You can
   **withdraw** it to keep editing, or **cancel** it, which deletes the working copy.
4. **A checker decides.** **Changes** lists what is waiting; the badge counts those waiting for you. The
   change shows what it does, item by item:
   - the project settings, payloads, endpoints (with their rules), error codes, field inventory and capabilities;
   - each item is marked **added**, **changed** or **removed**;
   - click an item to see its content before and after, side by side.

   The checker then chooses:
   - **Approve**: the working copy replaces the live project's content. The project keeps its id, its saved
     snapshots and the shared library's links.
   - **Send back**, with a comment saying what to change: the maker reworks the working copy and submits it
     again.

The rules:
- **Nobody approves their own change**, not even an admin.
- **One open change per project** at a time.
- **New projects** (empty, the sample, or imported) start as working copies, and go live when approved.
- **Deleting** a project is a change too: **Ask to delete…** in the project settings.
- **The shared library** works the same way. Adding project items to the library puts them in your own
  working copy of the library, started for you if needed, which goes to approval like any other change.
- **Direct edits.** A role with **Change live projects directly** skips approval: its edits to live projects
  take effect at once. If such an edit happens after a change started, approving that change would undo it, so
  SpecForge stops the approval. The maker then cancels the change and starts again.

### Setting it up

Sign-in and approval are set in the server's `specforge.yml` (or `application.yml`), under `specforge.auth`,
and take effect after a restart:

```yaml
specforge:
  auth:
    enabled: true            # false: no sign-in and no approval (one person on their own computer)
    four-eyes: true          # false: sign-in and roles, but changes go live at once
    default-role: Viewer     # for Bitbucket users at their first sign-in
    initial-admin-password: ""   # empty: a random one, in the log and data/initial-admin-password.txt
    max-failed-attempts: 5
    lock-minutes: 15
    bitbucket:
      enabled: true
      type: DATACENTER       # or CLOUD (bitbucket.org)
      url: https://bitbucket.example.com
```

**Administration → Sign-in** shows which ways are on. With `enabled: false`, there is no sign-in page, and
**Administration** keeps only the channel, segment and entity lists.

## 21. Versions

Every **capability**, **endpoint**, **object** (payload), **field** in the field inventory and **error code**
has a version number: 1, 2, 3 and so on.

- **Version 1** is given when the item first goes live.
- **The next version** is given each time the item changes:
  - with four-eyes approval, when the change is approved. A change raises each item it touched by one, however
    many times the maker saved in the working copy;
  - otherwise, with each save that changes the item.
- **Saving without a difference** doesn't make a new version.
- **Working copies** are never versioned.

What counts as a change to an item:

| Item | Changes include |
|---|---|
| Endpoint | its definition, route, request and responses, security, application and repository, and its processing rules |
| Object | its description and example, and its fields (adding, removing or changing any of them) |
| Field | its type, checks, description, example and error codes |
| Error code | its message, HTTP status, category and description |
| Capability | its name, code, description, channels, segments and entities, and the APIs linked to it |

Where to see versions:
- The version shows as a chip, e.g. **v3**:
  - next to an endpoint's or object's name;
  - on the selected capability;
  - on each row of the field inventory and the error codes;
  - in a **Version** column in the Endpoints list.
- **In a working copy**, the chip shows the live version. An item that isn't live yet shows **new**.
- **On a change**, each item shows the version it moves to, e.g. **v2 → v3**, or **new · v1**.

**History.** Click the chip to see every version of the item. Each one shows:
- when it was made, and by whom: for an approved change, the maker, with the checker named in the note;
- the change it came from, with **Open the change**;
- a side-by-side view of what that version changed from the one before.

Removing an item records a last version marked **removed**. If the item is added back, its history continues
from there.

Items are known by their name: an error code by its code, a capability by its path from L1, e.g.
*Payments › Cards*. **Renaming an item, or moving a capability, starts a new history at version 1.** The old
name's history ends with "removed".

Projects that existed before versions were added get version 1 of everything when SpecForge starts.

## 22. Database design

**Database** in the project menu designs the project's database: tables, the links between them, indexes and
views. Choose the database at the top: **Oracle**, **MariaDB**, **PostgreSQL** or **MySQL**. That choice is
used for the DDL, the ER diagram's title and the generated code.

### Start from your objects

**Create from objects…** drafts tables from objects. The objects your Persist rules save are ticked; tick
others if you want.

- **One table per object**, named in snake case: `QrCode` becomes `qr_code`.
- **One column per field**, in snake case: `qrType` becomes `qr_type`. Each column has a type and size, is
  required if the field is, and is linked to its field.
- **Primary key**: the object's `id` field. Otherwise its first required field named like `qrId` or
  `paymentId`. Otherwise a new `id` UUID column.
- **A field holding another object** (e.g. `merchant`) becomes a link to that object's table (`merchant_id`).
  If the object also has a matching value field (e.g. `merchantId`), the two become one column that stores the
  field and links.
- **A list of objects** (e.g. `lines`) becomes a link from their table back to this one, with *on delete
  cascade*.
- **Nested data** with no table of its own goes into a JSON column.
- **Links get an index.**
- **Objects that already have a table are left alone.**

### Tables

Each table has a name, an optional description, and the object it stores. The columns are:

| Column setting | What it does |
|---|---|
| **Type** | VARCHAR, CHAR, TEXT, SMALLINT, INTEGER, BIGINT, DECIMAL, BOOLEAN, DATE, TIME, TIMESTAMP, UUID, BLOB or JSON. Each database gets its own type: UUID is `UUID` in PostgreSQL and MariaDB, `RAW(16)` in Oracle and `BINARY(16)` in MySQL. |
| **Size** | Characters for VARCHAR and CHAR; precision and scale for DECIMAL |
| **Key**, **Required**, **Unique** | Primary key, NOT NULL and UNIQUE |
| **Default** | A default value, written as SQL, e.g. `0` or `CURRENT_TIMESTAMP` |
| **Stores field** | The field of the table's object that the column holds. The generated entity maps the field to this column. |
| **Links to** | A foreign key: the table, the column (its primary key by default), and what happens when the row it points to is deleted (no action, cascade, set null or restrict) |
| **Description** | A comment on the column in the database |

**Indexes** list their columns, are optionally unique, and get a name of their own or a made-up one.

- **Renaming a table** renames the links and views that use it.
- **Deleting a table** isn't allowed while another table links to it or a view uses it.
- **Problems** across the design are listed at the top. They don't stop you saving. They include:
  - a link to a column that is gone;
  - a table without a primary key;
  - linked columns of different types;
  - a reserved word used as a name.

### Views

**Build it**: choose the table it starts from, join other tables (JOIN or LEFT JOIN, on a column of the view =
a column of the joined table), pick the columns it shows (each `table.column` or an SQL expression, with an
optional name) and, optionally, a condition. **Write SQL** instead takes a SELECT as written. It goes into every
database's DDL as is, so write SQL that each of your databases accepts. Each view shows the SELECT it runs.

### ER diagram and DDL

- **ER diagram** shows:
  - the tables, with their columns marked PK, FK and UK;
  - the links: one-to-many, or zero-or-one when the linking column can be empty;
  - the views, with the tables they read.

  It is in Mermaid and PlantUML, and also under **Diagrams** and in its download.
- **DDL** writes the schema for any of the four databases:
  - CREATE TABLE statements with keys, NOT NULL, UNIQUE and defaults;
  - comments;
  - foreign keys, added after all the tables, so the order of tables never matters;
  - indexes;
  - CREATE OR REPLACE VIEW statements.

  View or copy it, or **Download .sql**.

The DDL has been run on real PostgreSQL 17, MySQL 8.4, MariaDB 11.4 and Oracle 23 Free.

### In the generated code

- **Entities**: the generated entity for an object uses its table (`@Table(name = "qr_code")`), and each field
  its designed column (`@Column(name = "qr_type")`). When the primary key stores one of the object's fields,
  that field is the entity's id.
- **Schema**: the DDL for the project's database is the Flyway migration
  `src/main/resources/db/migration/V1__schema.sql`.
- **Dependencies**: the project gets Flyway, Flyway's module for that database, and its JDBC driver.
- **Running locally** with H2, as before, Hibernate makes the tables and Flyway is off.
- **The database profile**: run with `--spring.profiles.active=oracle` (or `postgresql`, `mysql`, `mariadb`) to use
  the real database. Set `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`. Flyway then creates the schema, and Hibernate
  only uses it.

Like everything else in a project, the design travels in the export, goes through approval, shows in **Compare
with earlier output**, and has versions: each table and view gets its next version when it changes.


## 23. Repository intelligence

**Discover** in the top bar is where SpecForge reads your current repositories, finds the objects and fields they
define, and keeps them in two inventories. It is the first step towards a standard set of fields and objects. You
need the **View repository intelligence** permission to see it. Admin, SA Maker and SA Checker have it.
**Manage and scan repositories** (Admin) adds repositories and starts scans. Repository content is treated as
confidential and is never sent anywhere.

### Add a repository

**Add repository** registers one of three kinds:

- **Git URL**: an HTTPS URL and, optionally, a **branch** (empty: the default branch). For a private repository,
  give a **token** when you start a scan, or choose a **server secret**: a token the administrator gave the
  server (`specforge.intel.git-credentials`). Tokens are used for that scan only, and never stored. SSH URLs and
  URLs with a password in them are refused.
  - A token is sent with a **User name**, which starts as your SpecForge user name: a personal access token on
    Bitbucket Server or Data Center needs its owner's Bitbucket user name. For a Bitbucket Cloud repository, project
    or workspace access token, change it to `x-token-auth`. (With sign-in off, an empty user name means
    `x-token-auth`.) The scan's log says which user name was sent, never the token.
- **Folder on the server**: a folder SpecForge can read. With sign-in on, only folders under
  `specforge.intel.local-roots` are allowed.
- **Upload from this computer**: choose a folder (or a `.zip` of one) on your own computer. **Add, upload and scan**
  copies its files to the SpecForge server and starts a scan.
  - In a chosen folder, the folders scans never read (build output, dependencies, tests, `.git`) are left out before
    anything is sent, and the dialog says how many files and how much will go.
  - The files are kept on the server, in its repository workspace, and only scanned there: nothing in them is run, and
    they aren't sent anywhere else. If the folder or `.zip` has a single top folder, paths start inside it.
  - **Upload new files** (the cloud button on the repository's row) replaces them with a newer copy and scans again,
    so the scan's changes show what changed since the last upload. A failed upload leaves the previous files as they
    were.
  - An upload can be up to 500 MB unpacked (`specforge.intel.upload-max-bytes`) and 50,000 files. Files larger than a
    scan reads (2 MB) are left out, and the upload says so. Archive paths that would land outside the repository's
    folder are refused.
  - Uploading needs **Manage and scan repositories**, like adding any repository. An uploaded repository stays one:
    to scan the same code from Git instead, add a new repository.

Optionally set a **business domain**, which every object found is given; without one, a domain is inferred from
package names and shown as *inferred*. **Only these paths** and **Not these paths** take glob patterns such as
`src/main/**`. Build output, dependencies, `.git`, and `src/test` are always skipped.

### Scan

Press ▶ on a repository and choose:

- **Full**: reads every file again;
- **Incremental**: reads only files whose content changed since the last scan.

Scans run in the background, one per repository at a time, and never slow SpecForge down for others. The list
shows progress, and **Cancel** stops a scan. What it already read is kept, and nothing is marked removed. A Git
repository is cloned at the branch's latest commit, and the commit is recorded. Nothing in a repository is ever
run: files are only read.

**Scan history** lists every scan. Open one to see the files read, unchanged, unsupported and failed, the objects
and fields added, changed and removed, and every change it found.

**When a scan fails.** A scan that can't fetch the repository says why, and, when it recognizes the error, what
usually causes it: for example, a certificate Java doesn't trust (a company certificate authority), a host name
that doesn't resolve, a proxy in the way, refused credentials, or a branch that doesn't exist. To see every step:

1. Open **Administration → Logs**, and type the start of the scan's id (as in Scan history) in **Containing**, or
   filter on its **Request**: a scan's entries are marked `scan-` and the first eight characters of its id.
2. The log shows, in order:
   - what the scan reads: the repository (without any user name or password), branch, include and exclude paths;
   - for Git: the credentials it uses (which kind, never the token), the timeout, the proxy and certificate settings
     Java will use, whether the host name resolves, each Git step (receiving objects, checking out), and the commit;
   - how many files it will read, a progress line every 15 seconds, any file it can't read, and any file that took
     more than 2 seconds;
   - how it ended: files, technologies, objects and fields found, and how long it took.
3. If a Git step fails, the log lists every cause, innermost last, and a **Likely cause**.
4. **Detailed logging** adds a line for every file (what read it, and how many objects and fields it found), the
   files left out and why, and Git's quicker steps.

SpecForge fetches Git repositories itself, inside Java, so it doesn't use `git config` or the computer's proxy
settings. Behind a proxy, start it with `-Dhttps.proxyHost=<host> -Dhttps.proxyPort=<port>`; for a company
certificate authority, with `-Djavax.net.ssl.trustStore=<file> -Djavax.net.ssl.trustStorePassword=<password>`.

### What SpecForge reads

| Technology | Read | What |
|---|---|---|
| Java (and Spring Boot) | yes | classes, records and enums that carry data: DTOs, JPA entities and embeddables, value objects. Fields with their type, Jackson names, Bean Validation, JPA `@Column`, OpenAPI `@Schema` and Javadoc; inheritance, composition, collections, JPA associations, nested types |
| OpenAPI 3, Swagger 2 | yes | component schemas and definitions, inline request and response bodies, and which operations use each schema (request or response) |
| JSON Schema | yes | the schema and its `$defs` / `definitions`, with references across files |
| Kotlin, TypeScript, JavaScript, COBOL, RPG, IBM i DDS and CL, SQL, XSD, Protobuf | detected only | files are found, counted and reported as **unsupported**; nothing is extracted from them yet |
| JSON, YAML, XML on their own; Maven, Gradle, npm | detected | data formats and build files, with nothing to extract |

A repository can mix technologies. Each file is detected on its own, from its name and content: an OpenAPI file
inside a Java repository is read as OpenAPI. A Java class counts as data when it is a record or enum, a JPA entity,
uses data annotations, or is named or packaged like one (…Dto, a `dto` or `model` package). Each object records why.

What a read file uses but SpecForge doesn't model (for example `oneOf`, or a field typed by a generic parameter) is
kept as written and listed with the scan under **Not extracted**. A file that can't be read is listed with the
reason. What was found in it before is kept.

### The inventories

**Discovered objects** and **Discovered fields** hold what the repositories define, exactly as written. They are
never changed by standardization. Search, filter (repository, technology, type, business domain, required) and
sort, a page at a time. The filters are part of the page address, so you can share a filtered list.

An object shows:

- **where it comes from**, as a trail: repository → branch and commit → file and line → object;
- its **fields**, with the name in the source and when serialized, the type as written and normalized, length,
  precision, scale, required, nullability (or "not stated"), default, validation constraints, allowed values,
  description and annotations;
- its **relationships**: what it extends, contains or refers to, and what refers to it. A name is linked to an
  object only when it matches exactly one object of the repository. Otherwise it shows as *not resolved*;
- its **source**, with its lines highlighted. If the file has changed since the scan, it says so;
- **facts and inferences** kept apart: what the source states, and what SpecForge concluded (marked as such);
- its **history**: every change scans found, with the commit.

### Change detection

Every scan compares what it reads with what was found before. New objects and fields are added. Changes are
recorded with what changed (for example `lengthMax 12 → 20`). Things no longer found are marked removed: they stay
in the inventory, with their history, under **Include removed**. Scanning unchanged files records nothing, so a
scan can be repeated safely.

### Semantic analysis

The analysis compares the discovered fields and objects, in the background, when someone with **Review
standardization** chooses **Run analysis**. Its results are stored: Field similarity, Object similarity, Duplicate
candidates and the workbench show the last analysis, and opening them never runs it again. It needs nothing but the
database: no source, schema or field leaves the server.

- Each of those pages says when the analysis last ran and what it found.
- After a scan that changed what was found, they also say which repositories have changed since, and that the results
  don't include those changes until the analysis runs again.
- To have it run after every scan that changes something, an administrator sets
  `specforge.intel.analyse-after-scan: true`.

**Field similarity** lists pairs of fields that may mean the same thing. Each is scored on several factors, each
shown with its reason under **Evidence**: the name (with abbreviations written out, so `custId`, `customerId` and
`customerIdentifier` read alike), the type, constraints (length, pattern, values), the description, the object it is
in, its business domain, and whether it is used in requests or responses. A factor with nothing to compare says
*no evidence* and doesn't count.

- **A name alone never makes a strong match.** High confidence needs a close name, the same type and three more
  agreeing facts; medium needs two.
- **Distinctions are kept.** Names that differ by a qualifier (`firstName` / `lastName`, `billingAddress` /
  `shippingAddress`) are never matched. Names where each has a word the other lacks (`customerId` / `customerName`,
  `countryCode` / `postalCode`, `line1` / `line2`) are at most low confidence. A word naming the other field's
  object is context, not a difference: `Customer.name` can match `customerName`.
- **Conflicts** (a different maximum length, required in one but optional in the other) are listed, not hidden.

**Duplicate candidates** groups matching fields with a name they could share (written in full words, the one used
most). Groups never join fields known to differ: if `street` resembles both `line1` and `line2`, `line1` and `line2`
still stay apart.

- The groups are a tree: the proposed names come first, a page at a time, with how many fields and repositories each
  has. Open a name to see its repositories, and a repository to see its fields. Only what you open is loaded.
- **Find** looks in the proposed names, the field names and the object names. **Across repositories only** keeps the
  groups that span more than one repository.
- To declare fields the same yourself, open a group, select the fields (or a whole repository's) and choose **Accept
  selected as one**. **Draft canonical field** drafts one from the selected fields, or from the whole group.

**Object similarity** compares objects field by field and classifies each pair: *exact duplicate*, *semantically
equivalent*, *structurally similar* (alike in shape, not in meaning), *partial overlap*, or *related* (one refers to
the other, or they share a key). Objects are never merged. Consolidation is recommended only for exact duplicates,
or for equivalents with no conflicts.

### Reviewing

With **Review standardization** (Administrator and SA Maker by default), open a candidate and choose **Accept**,
**Reject** or **Reopen**, with a comment if you like. Every decision is kept, with who took it, when, and the
evidence it was taken on, and is written to the audit log.

- A **rejected** candidate stays out of the lists while its evidence is the same. If either side changes in a later
  scan (its type, length, description…), it comes back for review with a note, and its history says the source
  has changed since.
- An **accepted** candidate stays accepted. If its source changes, it is flagged so you can check it still holds.

The **Review workbench** shows a discovered object on the left, the object it resembles most in the centre (matched
fields side by side, fields only one has, conflicts, evidence and the decision), and on the right the canonical
object the evidence suggests: its fields with their proposed names, and how many sources each has. It is a
recommendation only. Canonical definitions are published after approval, and discovered definitions are never
changed.

An optional AI adviser can add an opinion to the evidence, marked as inferred. None is built in, and none is
consulted unless `specforge.intel.ai.enabled` is set. An adviser that sends data to an outside service is also
refused unless `specforge.intel.ai.allow-external` is set.

### The canonical registry

The registry holds the organization's standard definitions. **Business domains** (customer, payments…) group them. A
name is unique within its domain.

- A **canonical field** is defined once: its type, format, description, lengths, range, pattern, allowed values and
  example, plus the other names it goes by in the repositories.
- A **canonical object** holds canonical fields, each with its property name and whether it is required. It can hold,
  refer to, or extend other canonical objects. Which fields an object holds is kept apart from the fields' own
  definitions, so a field is defined in one place whatever holds it.

**Drafting from the repositories.** In the review workbench, **Draft canonical …** turns the recommendation into a
draft canonical object. Each of its fields reuses the canonical field of the proposed name if there is one, or
becomes a draft field copied from the discovered field and the fields it matches.

- A field holding another object becomes a relationship only if that object is already mapped to a canonical object.
  Otherwise the draft tells you to create that one first: nothing is guessed.
- In **Duplicate candidates**, **Draft canonical field** does the same for a group, or for the fields you select.
- On a discovered field's page, **Draft canonical field** drafts one from that field alone (not offered for a field
  the last scan no longer found).
- What didn't fit (a field defined differently in two places, a list of objects) is listed when the draft opens.
- Drafting records where everything came from as proposed **mappings**. The discovered definitions are never
  changed.

**Versions and approval.**

1. Every canonical field and object starts as a draft (version 1). You can edit it until you **Submit for
   approval**. Submitting an object also submits its fields that are still drafts.
2. Someone with **Approve canonical definitions** (Administrator and SA Checker by default) approves or rejects it,
   in the **Approval queue** or on its page. When four-eyes approval is on, nobody approves what they submitted. A
   rejection needs a reason, and the maker can rework the draft and submit it again.
3. An object can only be approved once its fields, and the objects it relates to, have approved versions. Approval
   pins each of them to the version approved at that moment.
4. **An approved version never changes.** To change one, **Start version 2**. The approved version stays in force
   until the next one is approved, then it is *superseded*, but kept, so anything pinned to it still resolves.
5. **Versions** lists every version. **Changes** on a version shows what it changed, for example
   `maxLength: 12 → 20`.
6. Mappings proposed with a definition are approved with it. Mappings proposed later wait in the approval queue.

**Using canonical objects in a specification.** In **Canonical object selector**, choose a project and **Use in
project**.

- The approved version, and every object it needs at the versions it was approved with, is copied into the project
  as its own objects. The project's OpenAPI specification holds them as ordinary standalone components, and
  generated code needs nothing from the registry.
- Each copy remembers its canonical version. When a newer version is approved, **Update** moves the project to it.
  If the project changed its copy, the update says so and asks before replacing the changes.
- **Unlink** keeps the object in the project as its own.
- With four-eyes approval, a live project takes canonical objects through a change, like any other edit: open a
  change, use the objects in the working copy, and submit it.
- Project exports and working copies keep the link to the canonical version.

The **OpenAPI** tab of a canonical object shows its approved version as standalone components.

### Lineage

**Object lineage** and **Field lineage** trace a definition from end to end: repository → source file → discovered
object → discovered field → canonical field → canonical object → project field inventory → API specification (the
project's copy) → endpoint. Start from a canonical or discovered object or field, or use **Lineage** on its page (or
in the menu of a project field's **Canonical** tag).

- Each kind of item has its own column, from the repositories on the left to the endpoints on the right. Select an
  item to see how it is linked and the approval decisions behind it. **Trace from here** starts again from it, so you
  can move forwards and backwards.
- Every link is something stored: a scan read it, a mapping holds it, a canonical version lists it, a project keeps a
  copy, or an endpoint uses it. Nothing is linked because names look alike.
- Each link says how it is known. *Approved* links were approved by a reviewer. *Proposed* links are inferred by
  analysis and not reviewed yet. **Confirmed links only** hides the proposed ones.
- From a canonical object you see the repository objects and fields it came from, their source files, the field
  mappings and approvals, the specifications holding a copy, and the endpoints using them.
- From a canonical field you also see each project field inventory entry copied from it, with the version copied
  and whether the project changed it since. Lineage stops at that entry: a field inventory entry is copied into the
  project's objects by value, and which objects took it isn't recorded, so SpecForge doesn't guess from field names.
- The walk goes upstream and downstream from where it starts, never sideways. A field's lineage shows that field's
  sources and uses, not everything its canonical field is mapped to.

### Impact analysis

**Impact analysis** shows what a change touches and how badly. It covers three kinds of change:

- **Canonical version.** A draft, submitted or approved version, compared with the approved version before it. The
  approval queue and each canonical page link here. Each project's copy is compared with the version it actually
  holds: copies of canonical objects, and, for a canonical field, the field inventory entries copied from it (listed
  under the affected fields; no endpoint is traced from them, for the reason given under Lineage).
- **Repository change.** Pick a scan. Its changes are listed worst first, with the canonical definitions each one is
  mapped to. A changed field is followed through its mappings to the canonical field, then to the specifications and
  endpoints that carry it. The analysis also says whether the field now differs from its canonical definition.
- **Specification change.** A project change request, compared with the live project and judged for the live
  project's endpoints. If it changes a copy of a canonical object, it says the copy departs from the standard, and
  which repositories implement that object.

Every difference is judged twice, as a request and as a response, because the same change can be safe one way and
breaking the other:

| Change | As request (clients send it) | As response (clients read it) |
|---|---|---|
| New optional property | Additive | Additive |
| New required property | Breaking | Additive |
| Property removed | Potentially breaking | Breaking |
| Now required | Breaking | Compatible |
| Now optional | Compatible | Breaking |
| Tighter: lower max length, higher minimum, fewer allowed values, a pattern added | Breaking | Compatible |
| Looser: the opposite | Compatible | Potentially breaking |
| Different type (other than widening a number or relaxing to text) | Breaking | Breaking |
| Pattern or format replaced by another | Unknown | Unknown |
| Description only | Compatible | Compatible |

Each endpoint is judged in its own direction. A request body or a received message is data clients send. A response
or a sent message is data clients read. An object held inside another object inherits that object's use, and the
report shows the path ("via Customer.homeAddress"). When the facts don't settle a verdict, it says **Unknown** rather
than guessing. The report also lists the affected repositories, objects, fields and specifications.

### Dashboard

The **Dashboard** opens Repositories. Every figure is counted from the database when the page loads. Use
**Refresh** to count again.

- **Repositories:** repositories, successful and failed scans, discovered objects and fields, objects by technology,
  and recent scans. A scan's change count links to its impact analysis.
- **Standardization:**
  - canonical objects and fields (approved, of all);
  - duplicate candidates: field pairs not rated low, and object pairs classed as exact duplicates or semantically
    equivalent;
  - pending reviews: submitted versions, proposed mappings and open candidates;
  - coverage: the share of discovered fields and objects with an approved mapping, overall and per repository.
- **Reuse:** canonical objects used by at least one specification, how many specifications use them, the most
  reused objects, and approved objects no specification uses.

Working copies of changes are not counted as specifications.
