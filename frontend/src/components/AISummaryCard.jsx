import { BrainCircuit } from "lucide-react";

export default function AISummaryCard({ analysis }) {
  if (!analysis?.summary) return null;

  return (
    <section className="td-ai-summary">
      <div className="td-ai-block__heading">
        <div>
          <span className="td-kicker"><BrainCircuit size={14} /> Assessment detail</span>
          <h3>Analysis summary</h3>
        </div>
      </div>
      <p>{analysis.summary}</p>
    </section>
  );
}
