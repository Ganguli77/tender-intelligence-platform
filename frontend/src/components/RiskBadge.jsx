const riskMeta = {
  low: { label: "Low", color: "#22c55e", background: "rgba(34, 197, 94, 0.14)" },
  medium: { label: "Medium", color: "#eab308", background: "rgba(234, 179, 8, 0.16)" },
  high: { label: "High", color: "#ef4444", background: "rgba(239, 68, 68, 0.16)" },
  critical: {
    label: "Critical",
    color: "var(--danger-color)",
    background: "color-mix(in srgb, var(--danger-color) 16%, transparent)",
  },
};

export default function RiskBadge({ level }) {
  const normalizedLevel = String(level || "").trim().toLowerCase();
  if (!normalizedLevel || ["unknown", "not assessed", "not available"].includes(normalizedLevel)) return null;

  const knownRisk = riskMeta[normalizedLevel];
  const meta = knownRisk || {
    label: normalizedLevel.charAt(0).toUpperCase() + normalizedLevel.slice(1),
    color: "var(--color-text-muted)",
    background: "color-mix(in srgb, var(--color-text-muted) 12%, transparent)",
  };

  return (
    <span
      className="risk-badge"
      style={{ "--risk-color": meta.color, "--risk-background": meta.background }}
    >
      {`${meta.label} Risk`}
    </span>
  );
}
