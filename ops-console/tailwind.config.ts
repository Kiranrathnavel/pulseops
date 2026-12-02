import type { Config } from "tailwindcss";

const config: Config = {
  content: [
    "./src/pages/**/*.{js,ts,jsx,tsx,mdx}",
    "./src/components/**/*.{js,ts,jsx,tsx,mdx}",
    "./src/app/**/*.{js,ts,jsx,tsx,mdx}",
  ],
  theme: {
    extend: {
      fontFamily: {
        sans: ["var(--font-ibm-plex-sans)", "system-ui", "sans-serif"],
        mono: ["var(--font-ibm-plex-mono)", "ui-monospace", "SFMono-Regular", "monospace"],
      },
      colors: {
        frame: "#f6f6f7",
        sheet: "#ffffff",
        raised: "#fafafa",
        active: "#ededef",
        line: "#e8e8e8",
        rule: "#f1f1f2",
        control: "#d1d5db",
        ink: "#111111",
        muted: "#5f6368",
        faint: "#6b6b6b",
        accent: "#c2410c",
        "accent-bright": "#ea580c",
      },
    },
  },
  plugins: [],
};

export default config;
