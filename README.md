# iDempiere Request Orchestrator

Workflow on top of the native iDempiere requests (`R_Request`): configurable transitions with
effects, event triggers on any table, parent/child cascade, routing and a kanban Request Center.
It installs on a plain iDempiere 14. The dictionary ships inside the bundle as a 2Pack, so you
don't run any migration script.

## Features

- **Transitions and effects.** Actions per status (Start, Wait, Review, Transfer, Complete,
  Reopen...) with effects: set status, reassign, notify, validate, create a child request,
  create or update a record of any table, run an action on related requests.
- **Triggers.** React to new/changed records of any table with a JEXL condition. Example: a new
  sales lead opens a follow-up request, and the lead status is mirrored on the request status.
- **Cascade.** Successor/blocking links between requests. A request can't be completed while it
  still has open blocking children.
- **Routing.** Classification and auto-assignment by rules (round-robin by load), with an
  optional AI choice.
- **Request Center.** Kanban board with actions, updates, attachments, related requests and
  "mine/all" scopes, plus a visual routing map editor.
- **English base, pt_BR translation.** The dictionary is in English, with Brazilian Portuguese
  translations included.

## Requirements

- iDempiere 14 (current `master` of [idempiere/idempiere](https://github.com/idempiere/idempiere))
- PostgreSQL
- Java 21 to build

## Installation

1. Download `org.riskora.request.p2-<version>.zip` from the
   [releases](https://github.com/riskora-ai/idempiere-request-orchestrator/releases) and unzip
   it, for example to `/opt/request-orchestrator-p2`.
2. Stop the server and install the feature with the p2 director, from the iDempiere home:

   ```sh
   ./update-prd.sh file:///opt/request-orchestrator-p2 org.riskora.request.feature.feature.group
   ```

   Optional, for the AI choice with the Anthropic SDK:

   ```sh
   ./update-prd.sh file:///opt/request-orchestrator-p2 org.riskora.request.ai.feature.feature.group
   ```

3. Start the server. On startup the bundle applies the 2Packs it carries
   (`META-INF/2Pack_<version>.zip`) that aren't installed yet. Check the log for:

   ```
   Incremental2PackActivator.packIn: org.riskora.request /META-INF/2Pack_1.0.1.zip installed
   ```

   The 2Pack is never applied inside the p2 director. The director starts the iDempiere
   runtime too, but the install is deferred to the server start, which is the only place
   where it's complete (including the SQL that creates the access functions and indexes).

## Getting started

1. Log in to the tenant, not as System, and run **Requests > Create Default Request Flow**.
   It creates a status category with six statuses, a "General" request type and 17
   transitions. Check **Include Lead integration** to also create a "Sales" request type and the
   lead triggers.
2. Open **Requests > Request Center**.
3. Adjust the flow in **Request Routing** (transitions and effects), **Request Triggers** and
   **Routing Map**.

The Request Center shows the status category set in the client-level SysConfig
`RKR_REQUEST_STATUSCATEGORY_ID`. Without it, it shows the client's default (or only) category.

### AI (optional)

With `org.riskora.request.ai.feature` installed, set the SysConfig `REQO_AI_API_KEY` (and
optionally `REQO_AI_MODEL`). Without a key, classification and assignment fall back to the rules.

## Extending

The engine exposes OSGi services (`org.riskora.request.spi`): `IRequestExpressionEvaluator`,
`IRequestGuard`, `IRequestNotifier`, `IRequestAIChooser` and `IRequestLLM`. A plugin can
register its own implementation with a higher `service.ranking` to replace the default one.
For example, a different LLM provider, or notifications through another channel.

## Building

Clone next to an iDempiere 14 checkout that has already been built
(`mvn verify` in `idempiere`, which produces `org.idempiere.p2/target/repository`):

```
workspace/
├── idempiere/
└── idempiere-request-orchestrator/
```

```sh
cd idempiere-request-orchestrator
mvn verify -Didempiere.target=org.riskora.request.targetplatform
```

The p2 repository is written to `org.riskora.request.p2/target/repository`.

### Tests

Tests that don't need a database always run. The others extend `RequiresDatabase`: without
a database they're skipped, and with one they run against a database that has the plugin
installed and GardenWorld (client 11, or `REQO_TEST_CLIENT_ID`). Each test builds its own
data and rolls it back.

```sh
mvn verify -Didempiere.target=org.riskora.request.targetplatform \
  "-Dtycho.testArgLine=-DIDEMPIERE_HOME=$IDEMPIERE_HOME -DPropertyFile=$IDEMPIERE_HOME/idempiere.properties"
```

## Dictionary changes

See [docs/DICTIONARY.md](docs/DICTIONARY.md).

## License

[GNU General Public License v2](LICENSE), the same license as iDempiere.
