import { motion } from "motion/react";

interface BeeLogoProps {
  size?: number;
  state?: "idle" | "listening" | "speaking" | "thinking";
  accentPreset?: "NEON_GREEN" | "GOLD_AMBER";
}

export function BeeLogo({
  size = 56,
  state = "idle",
  accentPreset = "NEON_GREEN",
}: BeeLogoProps) {
  const primary = accentPreset === "NEON_GREEN" ? "#39FF14" : "#FFB800";
  const secondary = accentPreset === "NEON_GREEN" ? "#FFB800" : "#39FF14";
  const isAnimating = state !== "idle";

  return (
    <div
      className="relative inline-flex items-center justify-center shrink-0"
      style={{ width: size, height: size }}
    >
      <motion.svg
        viewBox="0 0 100 100"
        className="w-full h-full"
        animate={
          isAnimating
            ? { scale: [1, 1.05, 1], rotate: state === "thinking" ? [0, 6, -6, 0] : 0 }
            : { scale: 1, rotate: 0 }
        }
        transition={{
          duration: state === "listening" ? 0.9 : 1.5,
          repeat: isAnimating ? Infinity : 0,
          ease: "easeInOut",
        }}
      >
        {/* Hexagonal hive frame */}
        <polygon
          points="50,6 88,28 88,72 50,94 12,72 12,28"
          fill="#0D1217"
          stroke={primary}
          strokeWidth="2.5"
          strokeLinejoin="round"
        />

        {/* Left & Right Tech Wings */}
        <motion.ellipse
          cx="31"
          cy="40"
          rx="14"
          ry="9"
          transform="rotate(-24 31 40)"
          fill={primary}
          fillOpacity="0.16"
          stroke={primary}
          strokeWidth="1.5"
          animate={isAnimating ? { opacity: [0.45, 0.95, 0.45] } : { opacity: 0.7 }}
          transition={{ duration: 0.55, repeat: isAnimating ? Infinity : 0 }}
        />
        <motion.ellipse
          cx="69"
          cy="40"
          rx="14"
          ry="9"
          transform="rotate(24 69 40)"
          fill={primary}
          fillOpacity="0.16"
          stroke={primary}
          strokeWidth="1.5"
          animate={isAnimating ? { opacity: [0.45, 0.95, 0.45] } : { opacity: 0.7 }}
          transition={{ duration: 0.55, repeat: isAnimating ? Infinity : 0 }}
        />

        {/* Head & Antennae */}
        <line x1="44" y1="27" x2="38" y2="18" stroke={secondary} strokeWidth="2" strokeLinecap="round" />
        <line x1="56" y1="27" x2="62" y2="18" stroke={secondary} strokeWidth="2" strokeLinecap="round" />
        <circle cx="38" cy="18" r="2.2" fill={primary} />
        <circle cx="62" cy="18" r="2.2" fill={primary} />
        <circle cx="50" cy="34" r="9" fill={secondary} />

        {/* Segmented Thorax & Abdomen */}
        <ellipse cx="50" cy="57" rx="14" ry="18" fill={secondary} />
        <line x1="38" y1="50" x2="62" y2="50" stroke="#080A0C" strokeWidth="3.5" strokeLinecap="round" />
        <line x1="37" y1="59" x2="63" y2="59" stroke="#080A0C" strokeWidth="3.5" strokeLinecap="round" />
        <line x1="40" y1="68" x2="60" y2="68" stroke="#080A0C" strokeWidth="3" strokeLinecap="round" />

        {/* Visor eyes */}
        <rect x="44" y="32" width="12" height="4" rx="2" fill="#080A0C" />
        <circle cx="47" cy="34" r="1.2" fill={primary} />
        <circle cx="53" cy="34" r="1.2" fill={primary} />
      </motion.svg>
    </div>
  );
}
