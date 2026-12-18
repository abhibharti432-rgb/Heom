class AIProvider {
  constructor(providerName) {
    if (new.target === AIProvider) {
      throw new Error("AIProvider is an abstract class");
    }

    this.providerName = providerName;
  }

  async isAvailable() {
    throw new Error("isAvailable() must be implemented");
  }

  async generateResponse(messages) {
    throw new Error("generateResponse() must be implemented");
  }
}

module.exports = AIProvider;
