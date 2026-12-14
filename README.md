# iDempiere Request Orchestrator

A workflow layer for iDempiere requests (`R_Request`). It adds configurable transitions, event
triggers, parent/child cascade, routing and a kanban Request Center. It installs on a plain
iDempiere 14 and needs no migration scripts, because the dictionary ships inside the bundle.

![Request Center, kanban](docs/images/request-center-kanban.png)

## Features

- **Transitions with effects.** Each transition (Start, Wait, Review, Complete...) can set the
  status, reassign, notify, validate, create a child request, or create or update a record of
  any table.
- **Triggers.** Act on new or changed records of any table, with a JEXL condition. For
  example, a new lead opens a follow-up request.
- **Cascade.** A request can't be completed while it still has open blocking children.
- **Routing.** Rule-based classification and auto-assignment, with an optional AI choice.
- **Request Center.** List and kanban views, actions, updates, attachments and related
  requests. A visual map lets you edit the flow.
- English base, with a pt_BR translation.

| Request detail and actions | Routing Map |
|---|---|
| ![Request Center, list](docs/images/request-center-list.png) | ![Routing Map](docs/images/routing-map.png) |

## Install

1. Download `org.riskora.request.p2-<version>.zip` from the
   [releases](https://github.com/riskora-ai/idempiere-request-orchestrator/releases) and unzip it,
   for example to `/opt/request-orchestrator-p2`.
2. Stop the server, then run this from the iDempiere home:

   ```sh
   ./update-prd.sh file:///opt/request-orchestrator-p2 org.riskora.request.feature.feature.group
   # optional, AI choice with the Anthropic SDK:
   ./update-prd.sh file:///opt/request-orchestrator-p2 org.riskora.request.ai.feature.feature.group
   ```

3. Start the server. On startup the bundle applies its 2Packs. The log shows
   `Incremental2PackActivator.packIn: org.riskora.request ... installed`.

## Getting started

Log in to your tenant (not System) and run **Requests > Create Default Request Flow**. Check
**Include Lead integration** if you also want the lead triggers. Then open
**Requests > Request Center**.

![Create Default Request Flow](docs/images/create-default-flow.png)

To adjust the flow, use **Routing Map**, **Request Routing** and **Request Triggers**. Column
colors come from the **Color** field in **Request Status**. To hide "seen by" in the request
detail, set the SysConfig `REQO_READ_RECEIPT` to `N`.

**AI (optional):** install the AI feature, then set the SysConfig `REQO_AI_API_KEY` (and,
optionally, `REQO_AI_MODEL`). Without a key, routing uses the rules only.

## Extending

The engine's OSGi services are in `org.riskora.request.spi`: `IRequestExpressionEvaluator`,
`IRequestGuard`, `IRequestNotifier`, `IRequestAIChooser` and `IRequestLLM`. To replace one,
register your own implementation with a higher `service.ranking`.

## Build

You need Java 21 and an `idempiere` checkout next to this one that has already been built with
`mvn verify`.

```sh
mvn verify -Didempiere.target=org.riskora.request.targetplatform
```

The p2 repository is written to `org.riskora.request.p2/target/repository`. To run the tests
against a database with GardenWorld, add:

```sh
"-Dtycho.testArgLine=-DIDEMPIERE_HOME=$IDEMPIERE_HOME -DPropertyFile=$IDEMPIERE_HOME/idempiere.properties"
```

To change the dictionary, see [docs/DICTIONARY.md](docs/DICTIONARY.md).

To release, add the version to `CHANGELOG.md` and push a tag `vX.Y.Z`. The CI sets that
version on every bundle and feature and publishes the release with the changelog entry.

## License

[GPL v2](LICENSE), the same license as iDempiere.
