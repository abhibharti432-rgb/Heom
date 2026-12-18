class AIRouter {
  constructor({ onlineProvider = null, offlineProvider = null } = {}) {
    this.onlineProvider = onlineProvider;
    this.offlineProvider = offlineProvider;
  }

  async ask(messages, memoryContext = "") {
    if (!Array.isArray(messages) || messages.length === 0) {
      throw new Error("Valid messages are required");
    }

    if (this.onlineProvider) {
      try {
        if (await this.onlineProvider.isAvailable()) {
          return await this.onlineProvider.generateResponse(messages, memoryContext);
        }
      } catch (error) {
        console.warn("Online AI unavailable:", error.message);
      }
    }

    if (this.offlineProvider) {
      if (await this.offlineProvider.isAvailable()) {
        return await this.offlineProvider.generateResponse(messages, memoryContext);
      }
    }

    throw new Error("No AI provider is currently available");
  }
}

module.exports = AIRouter;
