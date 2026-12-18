require("dotenv").config();

const express = require("express");
const helmet = require("helmet");
const cors = require("cors");
const { rateLimit } = require("express-rate-limit");

const GeminiProvider = require("./ai/providers/GeminiProvider");
const AIRouter = require("./ai/AIRouter");
const { GoogleGenAI } = require("@google/genai");

const app = express();

app.disable("x-powered-by");
app.use(helmet());

app.use(cors({
  origin: process.env.ALLOWED_ORIGIN || false,
  methods: ["GET", "POST"],
  allowedHeaders: ["Content-Type", "Authorization"]
}));

app.use(express.json({ limit: "1mb" }));

app.use(rateLimit({
  windowMs: 15 * 60 * 1000,
  limit: 100,
  standardHeaders: "draft-8",
  legacyHeaders: false
}));

const gemini = new GeminiProvider();

const aiRouter = new AIRouter({
  onlineProvider: gemini
});

const imageRateLimit = rateLimit({
  windowMs: 15 * 60 * 1000,
  limit: 5,
  standardHeaders: "draft-8",
  legacyHeaders: false
});

app.get("/health", (req, res) => {
  res.status(200).json({
    status: "ok",
    app: "OM Pro Backend",
    message: "Backend is running"
  });
});

app.post("/api/chat", async (req, res) => {
  try {
    const { messages, memoryContext = "" } = req.body || {};

    if (!Array.isArray(messages) || messages.length === 0 || messages.length > 20) {
      return res.status(400).json({
        error: "Provide between 1 and 20 messages"
      });
    }

    const validMessages = messages.every(message =>
      message &&
      ["user", "assistant"].includes(message.role) &&
      typeof message.content === "string" &&
      message.content.trim().length > 0 &&
      message.content.length <= 8000
    );

    if (!validMessages) {
      return res.status(400).json({
        error: "Invalid message format"
      });
    }

    if (typeof memoryContext !== "string" || memoryContext.length > 10000) {
      return res.status(400).json({
        error: "Invalid memory context"
      });
    }

    const response = await aiRouter.ask(messages, memoryContext);

    res.status(200).json({
      success: true,
      text: response.text,
      source: response.source
    });

  } catch (error) {
    console.error("Chat API error:", error.message);

    res.status(503).json({
      success: false,
      error: "AI service is temporarily unavailable"
    });
  }
});

// AI Image Generation
app.post("/api/images/generate", imageRateLimit, async (req, res) => {
  try {
    const prompt = req.body?.prompt;

    if (typeof prompt !== "string" || !prompt.trim() || prompt.trim().length > 2000) {
      return res.status(400).json({ success: false, error: "Invalid image prompt" });
    }

    const apiKey = process.env.GEMINI_API_KEY;
    if (!apiKey) {
      return res.status(503).json({ success: false, error: "Gemini API key is not configured" });
    }

    const client = new GoogleGenAI({ apiKey });
    const response = await client.models.generateContent({
      model: process.env.GEMINI_IMAGE_MODEL || "gemini-3.1-flash-image",
      contents: prompt.trim(),
      config: { responseModalities: ["IMAGE"] }
    });

    const parts = (response.candidates || [])
      .flatMap(candidate => candidate.content?.parts || []);

    const generatedImage = parts.find(part => part.inlineData?.data)?.inlineData;

    if (!generatedImage) {
      return res.status(502).json({ success: false, error: "AI did not return an image" });
    }

    res.status(200).json({
      success: true,
      text: "आपकी तस्वीर तैयार है।",
      imageBase64: generatedImage.data,
      mimeType: generatedImage.mimeType || "image/png",
      source: "GEMINI_IMAGE"
    });
  } catch (error) {
    console.error("Image generation error:", error.message);
    res.status(503).json({
      success: false,
      error: "Image generation is temporarily unavailable"
    });
  }
});

const PORT = Number(process.env.PORT) || 3000;

app.listen(PORT, "127.0.0.1", () => {
  console.log(`OM Pro Backend running on port ${PORT}`);
});
