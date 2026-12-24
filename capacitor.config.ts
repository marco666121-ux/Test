import type { CapacitorConfig } from "@capacitor/cli";

const config: CapacitorConfig = {
  appId: "com.darkai.app",
  appName: "Dark AI",
  webDir: "dist",
  backgroundColor: "#030407",
  android: {
    allowMixedContent: false,
    backgroundColor: "#030407",
  },
};

export default config;
