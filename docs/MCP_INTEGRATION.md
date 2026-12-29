# MCP Integration (Phase 3)

## Transport honesty (read first)
CodePilot implements the MCP **Streamable HTTP** transport: JSON-RPC 2.0
`initialize` → `notifications/initialized` → `tools/list` / `tools/call` /
`ping` over HTTP(S), with `Mcp-Session-Id` propagation and acceptance of either
`application/json` or `text/event-stream` responses (`Accept: application/json,
text/event-stream`), per the official MCP specification.

The **stdio transport is NOT supported** — deliberately and explicitly in code
and UI copy: stock Android cannot spawn local server processes, and offering a
stdio option that can never run would be fake compatibility. SSE-only legacy
transports are likewise not claimed. No server compatibility is asserted
beyond "answers this protocol over HTTP"; every failure is surfaced with the
server's HTTP status / JSON-RPC error message rather than papered over.

## Pieces
- `domain/mcp/McpClient.kt` — protocol client. URL policy reuses
  `ProviderUrls.requireSecure` (HTTPS everywhere; HTTP only loopback/RFC1918/
  `.local` endpoints the user typed). Optional bearer token from `ApiKeyStore`
  (`mcp:<id>`), never logged. `McpProtocol` pure parsers (tools list, content
  extraction incl. text/resource/structuredContent) are unit-tested.
- `data/db` — `mcp_servers` table (Room v3): name, URL, enabled, timestamps,
  last error. Enable/disable is persistent and independent per server.
- `ui/screens/McpScreen.kt` — server cards (enabled switch, token badge,
  last-connected/error, diagnostics line), Connect+list-tools, Ping, Edit
  (token blank = keep existing; explicit Clear-token), Delete with confirm,
  discovered tools with descriptions + input schemas.
- **Approval flow for calls** (two explicit steps, because one misclick must
  never send arguments): Call dialog (edit JSON arguments) → Review dialog
  (server + tool + exact arguments, "Send call") → result shown verbatim.
  Disabled servers cannot connect or call. Unavailable servers degrade to a
  readable diagnostics line; the rest of the app is unaffected.

## Diagnostics shown
Connect result text (server name/version + protocol when provided), HTTP codes,
JSON-RPC error codes/messages, tool counts, ping outcome, last-error persisted
per server. There is no background auto-reconnect in v1: connection is a
user action (session is re-established on next Connect/Call/Ping if dropped).

## Limits / future (Phase 4 candidates)
- No resources/prompts/sampling in UI; tools only (the spec asks discovery +
  calls). No agent-orchestrator MCP tool exposure yet (Phase 3 = user-driven).
- No OAuth flows (bearer tokens only), no server-sent GET stream handling
  beyond per-request SSE responses. Unverified against a live MCP server in
  this sandbox (protocol logic unit-tested with canned payloads).
