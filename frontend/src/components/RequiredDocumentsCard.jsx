import { useMemo, useState } from "react";
import { FileCheck2 } from "lucide-react";

export default function RequiredDocumentsCard({ documents = [] }) {
  const normalizedDocuments = useMemo(() => (Array.isArray(documents) ? documents : []), [documents]);
  const [checked, setChecked] = useState({});

  const completed = normalizedDocuments.filter((_, index) => checked[index]).length;

  return (
    <section className="ai-glass-card ai-check-card td-ai-checklist">
      <div className="ai-card-head">
        <span><FileCheck2 size={18} /> Documents to prepare</span>
        {normalizedDocuments.length > 0 && (
          <strong>Marked {completed} of {normalizedDocuments.length}</strong>
        )}
      </div>
      {normalizedDocuments.length ? (
        <div className="ai-check-list">
          {normalizedDocuments.map((item, index) => (
            <label key={`${item}-${index}`}>
              <input
                type="checkbox"
                checked={Boolean(checked[index])}
                aria-label={`Mark as prepared: ${item}`}
                onChange={(event) => setChecked((current) => ({ ...current, [index]: event.target.checked }))}
              />
              <span>{item}</span>
            </label>
          ))}
        </div>
      ) : <p className="ai-panel-copy">No required documents were returned by the analysis.</p>}
      {normalizedDocuments.length > 0 && (
        <p className="td-checklist-note">This local checklist does not upload or verify documents.</p>
      )}
    </section>
  );
}
