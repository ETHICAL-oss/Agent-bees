import { useEffect } from "react";
import { motion } from "motion/react";
import { BeeLogo } from "./BeeLogo";

interface SplashScreenProps {
  accentPreset: "NEON_GREEN" | "GOLD_AMBER";
  onFinish: () => void;
}

export function SplashScreen({ accentPreset, onFinish }: SplashScreenProps) {
  useEffect(() => {
    const timer = window.setTimeout(onFinish, 1200);
    return () => window.clearTimeout(timer);
  }, [onFinish]);

  return (
    <div className="fixed inset-0 z-50 flex flex-col items-center justify-center bg-[#080A0C] px-6">
      <motion.div
        initial={{ opacity: 0, scale: 0.92 }}
        animate={{ opacity: 1, scale: 1 }}
        transition={{ duration: 0.35, ease: [0.16, 1, 0.3, 1] }}
        className="flex flex-col items-center text-center"
      >
        <BeeLogo size={104} state="thinking" accentPreset={accentPreset} />
        <h1 className="mt-6 text-3xl font-bold tracking-tight text-[#F1F5F9]">
          AGENT BEE
        </h1>
        <p className="mt-2 text-sm text-[#94A3B8]">
          Android AI Assistant · Local GGUF, Voice &amp; Online Companion
        </p>
        <button
          type="button"
          onClick={onFinish}
          className="mt-8 px-5 py-2 text-xs font-medium text-[#080A0C] bg-[#39FF14] rounded-lg hover:bg-[#52FF33] transition-colors whitespace-nowrap"
        >
          Enter Workspace
        </button>
      </motion.div>
    </div>
  );
}
