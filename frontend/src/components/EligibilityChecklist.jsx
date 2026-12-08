import { useMemo, useState } from "react";
import { CheckCircle2 } from "lucide-react";

export default function EligibilityChecklist({ requirements = [] }) {
  const normalizedRequirements = useMemo(() => (Array.isArray(requirements) ? requirements : []), [requirements]);
  const [completed, setCompleted] = useState({});
  const completedCount = normalizedRequirements.filter((_, index) => completed[index]).length;

  return (
    <section className="ai-glass-card ai-check-card td-ai-checklist">
      <div className="ai-card-head">
        <span><CheckCircle2 size={18} /> Eligibility to review</span>
        {normalizedRequirements.length > 0 && (
          <strong>Reviewed {completedCount} of {normalizedRequirements.length}</strong>
        )}
      </div>
      {normalizedRequirements.length ? (
        <div className="ai-check-list">
          {normalizedRequirements.map((item, index) => (
            <label key={`${item}-${index}`}>
              <input
                type="checkbox"
                checked={Boolean(completed[index])}
                aria-label={`Mark as reviewed: ${item}`}
                onChange={(event) => setCompleted((current) => ({ ...current, [index]: event.target.checked }))}
              />
              <span>{item}</span>
            </label>
          ))}
        </div>
      ) : <p className="ai-panel-copy">No eligibility criteria were returned by the analysis.</p>}
      {normalizedRequirements.length > 0 && (
        <p className="td-checklist-note">Marking a requirement reviewed does not confirm that your organization qualifies.</p>
      )}
    </section>
  );
}
