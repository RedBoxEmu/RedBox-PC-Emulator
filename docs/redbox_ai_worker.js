/**
 * RedBox PC Emulator v2.0.0 — Optional Self-Hosted Cloudflare Worker Proxy for RedBox AI v3
 *
 * Keeps your Google Gemini / OpenRouter / Groq API keys safely in Cloudflare Worker Secrets
 * instead of ever shipping private keys inside the Android APK.
 *
 * Quick Deploy (Free Tier — 100,000 requests/day):
 *   1. npx wrangler init redbox-ai-proxy
 *   2. Replace src/index.js with this file
 *   3. npx wrangler secret put GEMINI_API_KEY
 *   4. npx wrangler deploy
 *   5. Paste your https://redbox-ai-proxy.<you>.workers.dev URL into RedBox AI v3 Settings -> Cloud Proxy URL
 */

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, {
        headers: {
          "Access-Control-Allow-Origin": "*",
          "Access-Control-Allow-Methods": "POST, OPTIONS",
          "Access-Control-Allow-Headers": "Content-Type, Authorization",
        },
      });
    }

    if (request.method !== "POST") {
      return new Response("RedBox AI v3 Proxy Ready", { status: 200 });
    }

    try {
      const payload = await request.json();
      const messages = Array.isArray(payload.messages) ? payload.messages : [];
      const systemMsg = messages.find((m) => m.role === "system")?.content || "";
      const contents = messages
        .filter((m) => m.role !== "system")
        .slice(-12)
        .map((m) => ({
          role: m.role === "assistant" ? "model" : "user",
          parts: [{ text: String(m.content || "").slice(0, 6000) }],
        }));

      const geminiModel = env.GEMINI_MODEL || "gemini-2.5-flash";
      const geminiRes = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/${geminiModel}:generateContent?key=${env.GEMINI_API_KEY}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            system_instruction: systemMsg ? { parts: [{ text: systemMsg }] } : undefined,
            contents,
          }),
        }
      );

      const data = await geminiRes.json();
      if (!geminiRes.ok) {
        return new Response(JSON.stringify({ error: { message: data?.error?.message || "Upstream AI error" } }), {
          status: geminiRes.status,
          headers: { "Content-Type": "application/json" },
        });
      }

      const replyText = data?.candidates?.[0]?.content?.parts?.[0]?.text || "";
      // Return standard OpenAI-compatible response shape expected by RedBox AI v3
      return new Response(
        JSON.stringify({
          choices: [{ message: { role: "assistant", content: replyText } }],
        }),
        {
          headers: {
            "Content-Type": "application/json",
            "Access-Control-Allow-Origin": "*",
          },
        }
      );
    } catch (err) {
      return new Response(JSON.stringify({ error: { message: err?.message || "Worker error" } }), {
        status: 500,
        headers: { "Content-Type": "application/json" },
      });
    }
  },
};
