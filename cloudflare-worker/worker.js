/**
 * Orba Optional API Relay (Cloudflare Worker - Free Tier)
 * Deploy this in Cloudflare Workers dashboard if direct access to Gemini/OpenAI/Groq
 * requires a relay on your network. Your API key stays on your phone and is only forwarded.
 *
 * Supported routes:
 *   /gemini/...  -> https://generativelanguage.googleapis.com/...
 *   /openai/...  -> https://api.openai.com/...
 *   /groq/...    -> https://api.groq.com/openai/...
 *   /openrouter/... -> https://openrouter.ai/api/...
 */
export default {
  async fetch(request) {
    if (request.method === "OPTIONS") {
      return new Response(null, {
        headers: {
          "Access-Control-Allow-Origin": "*",
          "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
          "Access-Control-Allow-Headers": "*",
        },
      });
    }

    const url = new URL(request.url);
    const routes = [
      { prefix: "/gemini", target: "https://generativelanguage.googleapis.com" },
      { prefix: "/openai", target: "https://api.openai.com" },
      { prefix: "/groq", target: "https://api.groq.com/openai" },
      { prefix: "/openrouter", target: "https://openrouter.ai/api" },
    ];

    const matched = routes.find((r) => url.pathname.startsWith(r.prefix));
    if (!matched) {
      return new Response(
        JSON.stringify({
          status: "ok",
          service: "Orba Worker Relay",
          usage: "Use /gemini, /openai, /groq, or /openrouter as Base URL in Orba Settings.",
        }),
        { headers: { "Content-Type": "application/json" } }
      );
    }

    const restPath = url.pathname.slice(matched.prefix.length);
    const targetUrl = matched.target + restPath + url.search;

    const headers = new Headers(request.headers);
    headers.delete("host");
    headers.delete("cf-connecting-ip");
    headers.delete("cf-ipcountry");
    headers.delete("cf-ray");
    headers.delete("cf-visitor");

    const init = {
      method: request.method,
      headers,
      body: request.method === "GET" || request.method === "HEAD" ? undefined : request.body,
    };

    const upstream = await fetch(targetUrl, init);
    const respHeaders = new Headers(upstream.headers);
    respHeaders.set("Access-Control-Allow-Origin", "*");

    return new Response(upstream.body, {
      status: upstream.status,
      statusText: upstream.statusText,
      headers: respHeaders,
    });
  },
};
