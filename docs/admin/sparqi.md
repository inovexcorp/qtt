# SPARQi Setup

SPARQi is the optional AI assistant in the route editor ([what it does](../user-guide/sparqi.md)). It works with any
service that offers an OpenAI-compatible chat completions API: OpenAI, Azure OpenAI, a LiteLLM proxy (for Anthropic,
Google, AWS Bedrock and others), or a local model through Ollama.

## Turning it on

```bash
SPARQI_ENABLED=true
SPARQI_LLM_BASE_URL=https://api.openai.com/v1
SPARQI_LLM_API_KEY=sk-...
SPARQI_LLM_MODEL=gpt-4o-mini
```

All three `SPARQI_LLM_*` values are required when SPARQi is on. Once QTT restarts, editors see the **SPARQi** button on
route pages, and the Settings page shows its usage.

Choose a model that supports tool (function) calling: SPARQi looks ontology terms up through tools.

## Providers

| Provider | `SPARQI_LLM_BASE_URL` | `SPARQI_LLM_MODEL` |
|---|---|---|
| OpenAI | `https://api.openai.com/v1` | a model name, for example `gpt-4o-mini` |
| Azure OpenAI | `https://<resource>.openai.azure.com/openai/deployments/<deployment>` | the deployment name |
| LiteLLM proxy | `http://litellm:4000` (or its `/v1` path) | a `model_name` from the proxy's configuration |
| Ollama | `http://ollama:11434/v1` | a pulled model, for example `llama3.1` |

**LiteLLM** gives one OpenAI-compatible endpoint in front of many providers, with key management, fallbacks and spend
tracking. A minimal configuration:

```yaml
# litellm_config.yaml
model_list:
  - model_name: claude-sonnet
    litellm_params:
      model: anthropic/claude-sonnet-4-5
      api_key: os.environ/ANTHROPIC_API_KEY
  - model_name: gpt-4o
    litellm_params:
      model: openai/gpt-4o
      api_key: os.environ/OPENAI_API_KEY
```

```bash
litellm --config litellm_config.yaml --port 4000
```

Then set `SPARQI_LLM_BASE_URL=http://<litellm-host>:4000`, `SPARQI_LLM_MODEL=claude-sonnet` and the LiteLLM key as
`SPARQI_LLM_API_KEY`.

From inside a container, a proxy on the host is `host.docker.internal` (Docker) or `host.containers.internal`
(Podman).

## Tuning

| Variable | Default | Meaning |
|---|---|---|
| `SPARQI_LLM_TIMEOUT` | `90` | Seconds to wait for a reply. Raise for slow or local models |
| `SPARQI_LLM_TEMPERATURE` | `0.7` | Lower (0.2–0.4) gives more predictable queries |
| `SPARQI_LLM_MAX_TOKENS` | `4000` | Longest reply |
| `SPARQI_SESSION_TIMEOUT` | `60` | Minutes of inactivity before a conversation ends |
| `SPARQI_MAX_CONVO_HISTORY` | `50` | Messages kept per conversation |
| `SPARQI_LOG_MESSAGES` | `false` | Log full LLM requests and responses. See [Data protection](#data-protection) |

## Usage and cost

Settings › **SPARQi** shows messages, sessions, tokens and an estimated cost. The estimate uses the prices you set,
per million tokens:

```bash
SPARQI_INPUT_TOKEN_COST=2.50    # USD per million input tokens (default)
SPARQI_OUTPUT_TOKEN_COST=10.00  # USD per million output tokens (default)
```

Set them to your model's prices for a meaningful estimate. `SPARQI_METRICS_ENABLED=false` stops recording usage.

## Data protection

Each request sends the route's template, its graphmart and layer IRIs, the user's messages, and ontology terms looked
up from Graph Studio. Generating test values can also send small samples of data read from the graphmart. Choose a
provider and contract that fit your data, or run a local model. API keys are never shown in the UI.

The QTT log records SPARQi activity such as the tools the model calls, the ontology terms they look up and the start of
the queries they run. It doesn't record whole conversations unless `SPARQI_LOG_MESSAGES=true`, which logs every request
and response in full, including any data in them. Turn it on only while troubleshooting.

## Troubleshooting

| Symptom | Check |
|---|---|
| No SPARQi button | `SPARQI_ENABLED=true`, and the user has the editor role. `GET /queryrest/api/sparqi/health` reports its state |
| "SPARQi couldn't generate values" or failed replies | The log (`docker logs qtt \| grep -i sparqi`): an unknown host or `401` means a wrong base URL or key; a timeout means a slow model (raise `SPARQI_LLM_TIMEOUT`) |
| Replies ignore the ontology | The model may not support tool calling; try another model |
| Conversations end quickly | Raise `SPARQI_SESSION_TIMEOUT` |
