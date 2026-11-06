"""Refresh provider-owned metadata without credentials; propose changes for review."""

import argparse
import concurrent.futures
import copy
import html.parser
import hashlib
import json
import pathlib
import re
import time
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[1]
CATALOG = ROOT / "apps/android/data/src/main/resources/assistant-providers.json"
PUBLIC = {
    "openrouter": "https://openrouter.ai/api/v1/models",
    "vercel-ai-gateway": "https://ai-gateway.vercel.sh/v1/models",
    "huggingface": "https://router.huggingface.co/v1/models",
    "opencode": "https://opencode.ai/inference/v1/models",
    "opencode-go": "https://opencode.ai/inference/go/v1/models",
    "cerebras": "https://api.cerebras.ai/public/v1/models",
    "nvidia": "https://integrate.api.nvidia.com/v1/models",
}
DOCS = {
    "openai": ("https://developers.openai.com/api/docs/models.md", "openai"),
    "anthropic": ("https://platform.claude.com/docs/en/models/overview.md", "claude"),
    "google": ("https://ai.google.dev/gemini-api/docs/models", "google"),
    "deepseek": ("https://api-docs.deepseek.com/quick_start/overview", "deepseek"),
    "moonshotai": ("https://platform.kimi.ai/docs/models.md", "kimi"),
    "moonshotai-cn": ("https://platform.kimi.com/docs/models", "kimi"),
    "kimi-coding": ("https://www.kimi.com/code/docs/kimi-code/models.html", "kimi-code"),
    "minimax": ("https://platform.minimax.io/docs/guides/models-intro.md", "minimax"),
    "minimax-cn": ("https://platform.minimax.cn/docs/guides/models-intro", "minimax"),
    "ant-ling": ("https://developer.ant-ling.com/en/docs/models/ling/", "ling"),
    "groq": ("https://console.groq.com/docs/models", "groq"),
    "fireworks": ("https://docs.fireworks.ai/guides/recommended-models.md", "fireworks"),
    "together": ("https://docs.together.ai/docs/serverless/models.md", "together"),
    "mistral": ("https://docs.mistral.ai/models", "mistral"),
    "qwen-token-plan": ("https://www.alibabacloud.com/help/en/model-studio/token-plan-personal-overview", "qwen"),
    "qwen-token-plan-cn": ("https://help.aliyun.com/zh/model-studio/token-plan-personal-overview", "qwen"),
    "zai": ("https://docs.z.ai/llms.txt", "zai"),
    "zai-coding-cn": ("https://docs.bigmodel.cn/cn/guide/models/text/glm-5.3", "glm"),
    "xai": ("https://docs.x.ai/developers/models", "grok"),
    "xiaomi": ("https://mimo.mi.com/docs/en-US/quick-start/model", "xiaomi"),
}
for region in ("ams", "cn", "sgp"):
    DOCS[f"xiaomi-token-plan-{region}"] = (
        "https://mimo.mi.com/docs/en-US/quick-start/faq/token-plan/Plans%26Pricing", "xiaomi"
    )


def fetch(url):
    request = urllib.request.Request(url, headers={"User-Agent": "Veyarc-catalog/1.0", "Accept": "text/markdown, application/json, text/html"})
    with urllib.request.urlopen(request, timeout=15) as response:
        data = response.read(8 * 1024 * 1024 + 1)
    if len(data) > 8 * 1024 * 1024:
        raise ValueError("source exceeds size limit")
    return data.decode("utf-8", errors="strict")


class VisibleText(html.parser.HTMLParser):
    def __init__(self):
        super().__init__()
        self.parts = []
        self.hidden = 0

    def handle_starttag(self, tag, attrs):
        if tag in ("script", "style", "nav", "footer"):
            self.hidden += 1
        if not self.hidden:
            if tag in ("tr", "p", "br", "li", "h1", "h2", "h3", "h4"):
                self.parts.append("\n")
            if tag in ("td", "th"):
                self.parts.append(" | ")
            if tag == "code":
                self.parts.append("`")
            if tag in ("span", "a", "td", "th"):
                self.parts.append(" ")
            if tag == "div":
                self.parts.append("\n")
            if tag in ("h1", "h2", "h3", "h4"):
                self.parts.append("## ")

    def handle_endtag(self, tag):
        if tag in ("script", "style", "nav", "footer"):
            self.hidden = max(0, self.hidden - 1)
        elif not self.hidden:
            if tag in ("tr", "p", "h1", "h2", "h3", "h4"):
                self.parts.append("\n")
            if tag == "code":
                self.parts.append("`")
            if tag in ("span", "a", "td", "th"):
                self.parts.append(" ")
            if tag == "div":
                self.parts.append("\n")

    def handle_data(self, data):
        if not self.hidden:
            self.parts.append(data)


def document_ids(body, kind):
    if "<html" in body.lower():
        parser = VisibleText()
        parser.feed(body)
        body = "".join(parser.parts)
    body = re.split(r"(?im)^#{1,6}\s+(?:(?:Deprecated|Retired|Discontinued|Legacy)\b|(?:已弃用|已停用|已下线|弃用|废弃|历史))", body)[0]
    if kind == "openai":
        body = body.split("## Browse", 1)[0]
        ids = re.findall(r"/api/docs/models/(gpt-[\w.-]+?)(?:\.md)?[)#]", body)
    elif kind == "claude":
        body = body.split("## Using the Models API", 1)[0]
        ids = re.findall(r"`(claude-(?:fable|opus|sonnet|haiku)-[\d-]+)`", body)
    elif kind == "google":
        body = body.split("## All Gemini 3 models", 1)[0]
        ids = re.findall(r'/docs/models/(gemini-[\w.-]+)["\)#]', body)
        ids = [id for id in ids if not any(part in id for part in ("live", "audio", "tts", "image", "banana", "omni", "transcribe", "embed", "translate"))]
    elif kind == "kimi":
        ids = re.findall(r"\|\s*`(kimi-[\w.-]+)`\s*\|", body)
    elif kind == "kimi-code":
        ids = re.findall(r"\|\s*`?((?:k3|kimi-for-coding)[\w.-]*)`?\s*\|", body)
    elif kind == "minimax":
        body = re.split(r"(?im)^#{1,6}\s+(?:Video|Audio)\b", body)[0]
        ids = re.findall(r"\[(MiniMax-M[\d.-]+(?:-Flash)?)\]", body)
    elif kind == "fireworks":
        body = body.split("## Migrating", 1)[0]
        ids = ["accounts/fireworks/models/" + id for id in re.findall(r"https://(?:app\.)?fireworks.ai/models/fireworks/([\w-]+)", body)]
        ids = [id for id in ids if not any(part in id for part in ("embedding", "reranker", "omni"))]
    elif kind == "together":
        body = body.split("## Chat", 1)[1].split("## Image", 1)[0]
        ids = []
        for line in body.splitlines():
            cols = [c.strip() for c in line.strip("|").split("|")]
            if line.startswith("|") and len(cols) > 4 and cols[3].isdigit():
                ids.append(cols[2])
    elif kind == "qwen":
        ids = re.findall(r"\|\s*`?((?:qwen|deepseek|glm)-?[\w.-]+)`?\s*\|", body)
        ids = [id for id in ids if not any(part in id for part in ("image", "audio", "tts", "asr", "realtime"))]
    elif kind == "grok":
        ids = re.findall(r"(?m)^\|\s*(grok-\d[\d.]*)\s*(?:\(|\|)", body)[:1]
    else:
        patterns = {
            "ling": r"\bLing-\d[\w.-]*",
            "groq": r"\b(?:openai/gpt-oss-\d+b|llama-[\d.]+-[\d]+b-(?:instant|versatile)|qwen/qwen[\w.-]+)",
            "glm": r'"model"\s*:\s*"(glm-[\w.-]+)"',
            "mistral": r"`(mistral-(?:large|small|medium)-[\w.-]+)`",
            "xiaomi": r"\bmimo-v\d[\w.-]*",
            "deepseek": r'"model"\s*:\s*"(deepseek-[\w.-]+)"',
        }
        ids = re.findall(patterns[kind], body)
        ids = [id for id in ids if not any(part in id for part in ("image", "video", "tts", "asr", "audio"))]
    ids = list(dict.fromkeys(id.rstrip(".") for id in ids))
    if not ids or len(ids) > 512:
        raise ValueError("document layout or model table was not recognized")
    return ids


def public_models(provider, body):
    rows = json.loads(body)["data"]
    if not isinstance(rows, list) or not rows or len(rows) > 4096:
        raise ValueError("invalid public model list")
    result = []
    for row in rows:
        id = row["id"]
        if any(part in id for part in (":batch", "-batch", "-free", ":free", "~", "contributor")):
            continue
        if row.get("deprecated") or row.get("lifecycle") == "retired":
            continue
        if provider.startswith("opencode") and (row.get("type") != "chat" or id == "big-pickle"):
            continue
        if provider == "vercel-ai-gateway" and row.get("type") != "language":
            continue
        arch = row.get("architecture", {})
        inputs = row.get("input_modalities", arch.get("input_modalities", row.get("modalities", {}).get("input")))
        outputs = row.get("output_modalities", arch.get("output_modalities", row.get("modalities", {}).get("output")))
        caps = row.get("capabilities", {})
        if outputs is not None and "text" not in outputs:
            continue
        value = {"id": id, "name": row.get("name", id)}
        if inputs is not None:
            value.update(vision=any(i == "image" or i.startswith("image/") for i in inputs), capabilitiesKnown=True)
        elif isinstance(caps.get("vision"), bool):
            value.update(vision=caps["vision"], capabilitiesKnown=True)
        # IDs-only listings cannot establish that a new model supports chat.
        elif provider == "nvidia":
            continue
        context = row.get("context_length") or row.get("context_window") or row.get("limit", {}).get("context") or row.get("limits", {}).get("max_context_length")
        output = row.get("max_tokens") or row.get("top_provider", {}).get("max_completion_tokens") or row.get("limit", {}).get("output") or row.get("limits", {}).get("max_completion_tokens")
        if context:
            value["contextWindow"] = context
        if output:
            value["maxOutputTokens"] = output
        parameters = row.get("supported_parameters", [])
        if isinstance(parameters, list) and "response_format" in parameters or caps.get("json_mode") is True or caps.get("structured_output") is True:
            value["jsonOutput"] = True
        efforts = (row.get("reasoning") or {}).get("supported_efforts", [])
        if provider == "vercel-ai-gateway":
            value.update(protocol="OPENAI_COMPATIBLE", basePath="/v1")
            efforts = next((o["values"] for o in row.get("reasoning_options", []) if o["type"] == "effort"), [])
        elif provider.startswith("opencode"):
            efforts = caps.get("reasoning", {}).get("effort", [])
        choices = list(dict.fromkeys(e.upper() for e in efforts if e.upper() in ("MINIMAL", "LOW", "MEDIUM", "HIGH", "XHIGH", "MAX")))
        if choices:
            value.update(efforts=["DEFAULT"] + choices, effortValues={e: e.lower() for e in choices}, reasoning=True,
                         catalogCompatibility={"thinkingFormat": "openrouter" if provider == "openrouter" else "openai"})
        result.append(value)
    if not result and provider != "nvidia":
        raise ValueError("no supported text models in response")
    return result


def refresh_provider(provider):
    id = provider["id"]
    if id not in PUBLIC and id not in DOCS:
        return provider, "manual: deployment/routing configuration or model-specific documentation needed"
    try:
        fingerprint = None
        if id in PUBLIC:
            candidates = public_models(id, fetch(PUBLIC[id]))
        else:
            url, kind = DOCS[id]
            body = fetch(url)
            if kind == "zai":
                links = list(dict.fromkeys(re.findall(r"https://docs.z.ai/guides/(?:llm|vlm)/[\w.-]+\.md", body)))
                if not links or len(links) > 24:
                    raise ValueError("model documentation index was not recognized")
                body = "\n".join(fetch(link) for link in links)
                kind = "glm"
            try:
                ids = document_ids(body, kind)
            except ValueError:
                if id != "xiaomi":
                    raise
                url, kind = DOCS["xiaomi-token-plan-cn"]
                body = fetch(url)
                ids = document_ids(body, kind)
            candidates = [{"id": model} for model in ids]
            if "<html" in body.lower():
                text = VisibleText()
                text.feed(body)
                body = "".join(text.parts)
            fingerprint = hashlib.sha256(re.sub(r"\s+", " ", body).strip().encode("utf-8")).hexdigest()
        existing = {m["id"]: copy.deepcopy(m) for m in provider["models"]}
        added = 0
        for candidate in candidates:
            model_id = candidate["id"]
            if not re.fullmatch(r"[\w@./:+-]{1,256}", model_id):
                raise ValueError("invalid model identifier")
            if model_id not in existing:
                existing[model_id] = {"id": model_id, "name": model_id, "efforts": ["DEFAULT"], "capabilitiesKnown": False}
                if id == "fireworks":
                    existing[model_id].update(protocol="OPENAI_COMPATIBLE", basePath="/v1")
                added += 1
            value = existing[model_id]
            if "catalogCompatibility" in candidate:
                candidate["catalogCompatibility"] = dict(value.get("catalogCompatibility", {}), **candidate["catalogCompatibility"])
            value.update(candidate)
            if not value.get("efforts") or len(value["efforts"]) != len(set(value["efforts"])):
                raise ValueError("invalid effort metadata")
            if not isinstance(value["name"], str) or not 1 <= len(value["name"]) <= 256:
                raise ValueError("invalid model name")
            if any(ord(char) < 32 or 127 <= ord(char) <= 159 for char in value["name"]):
                raise ValueError("control character in model name")
            for field in ("contextWindow", "maxOutputTokens"):
                if field in value and (type(value[field]) is not int or not 0 < value[field] <= 2147483647):
                    raise ValueError("invalid token limit")
        if len(existing) > 4096:
            raise ValueError("model count exceeds limit")
        result = dict(provider, models=list(existing.values()), source=PUBLIC.get(id) or url)
        note = f"checked; {added} new models"
        if fingerprint:
            result["documentationHash"] = fingerprint
            if fingerprint != provider.get("documentationHash"):
                note += "; documentation changed, review capability settings"
        if id == "nvidia":
            note = "IDs-only response; capability review needed for new models"
        return result, note
    except Exception as error:
        return provider, f"kept previous catalog: {type(error).__name__}: {error}"


def encode(catalog):
    lines = ["{", f'  "formatVersion": {catalog["formatVersion"]},', f'  "revision": {catalog["revision"]},',
             '  "source": ' + json.dumps(catalog["source"]) + ",", '  "providers": [']
    for index, provider in enumerate(catalog["providers"]):
        lines.append("    {")
        for key, value in provider.items():
            if key != "models":
                lines.append("      " + json.dumps(key) + ": " + json.dumps(value, ensure_ascii=False) + ",")
        lines.append('      "models": [')
        for i, model in enumerate(provider["models"]):
            lines.append("        " + json.dumps(model, ensure_ascii=False) + ("," if i + 1 < len(provider["models"]) else ""))
        lines.extend(["      ]", "    }" + ("," if index + 1 < len(catalog["providers"]) else "")])
    return "\n".join(lines + ["  ]", "}", ""])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--summary", type=pathlib.Path)
    args = parser.parse_args()
    catalog = json.loads(CATALOG.read_text(encoding="utf-8"))
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
        results = list(pool.map(refresh_provider, catalog["providers"]))
    notes = [f"- {provider['name']}: {note}" for provider, note in results]
    updated = [provider for provider, _ in results]
    if updated != catalog["providers"]:
        catalog.update(providers=updated, formatVersion=1, revision=max(int(time.time()), catalog.get("revision", 0) + 1))
        output = encode(catalog)
        if len(output.encode("utf-8")) > 4 * 1024 * 1024:
            raise ValueError("catalog exceeds Android cache limit")
        CATALOG.write_text(output, encoding="utf-8")
    summary = "Refresh official provider catalogs. Review new IDs, capabilities and effort settings before merging. Existing models are retained when a source fails or omits them.\n\n" + "\n".join(notes) + "\n"
    print(summary)
    if args.summary:
        args.summary.write_text(summary, encoding="utf-8")


if __name__ == "__main__":
    main()
