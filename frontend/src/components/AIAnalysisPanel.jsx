import {
  AlertTriangle,
  ArrowUpRight,
  BrainCircuit,
  CalendarClock,
  Info,
  RefreshCw,
  Sparkles,
} from "lucide-react";
import AISummaryCard from "./AISummaryCard";
import EligibilityChecklist from "./EligibilityChecklist";
import RequiredDocumentsCard from "./RequiredDocumentsCard";
import TenderChatBot from "./TenderChatBot";
import RiskBadge from "./RiskBadge";

const providerLabels = {
  gemini: "Gemini",
  openrouter: "OpenRouter",
  openai: "OpenAI",
  deterministic: "NexTender rules",
};

function getNumericMetric(value) {
  if (value === undefined || value === null || value === "") return null;
  const numeric = Number(String(value).replace("%", "").trim());
  return Number.isFinite(numeric) ? numeric : null;
}

function getAnalysisSource(analysis) {
  if (!analysis) return null;

  const provider = String(analysis.provider || "").toLowerCase();
  const providerLabel = providerLabels[provider];
  if (provider === "deterministic") {
    return {
      label: "NexTender rules",
      explanation: "Live AI was unavailable. This rules-based assessment uses the available tender information.",
    };
  }
  if (analysis.fallbackUsed && providerLabel) {
    return {
      label: `Fallback provider · ${providerLabel}`,
      explanation: "A fallback provider generated this analysis.",
    };
  }
  if (analysis.fallbackUsed) {
    return {
      label: "Fallback assessment",
      explanation: "The primary analysis was unavailable. A fallback assessment is being shown.",
    };
  }
  return {
    label: providerLabel ? `Generated with ${providerLabel}` : "Source not reported",
    explanation: providerLabel ? "" : "The analysis response did not identify its provider.",
  };
}

function formatAnalyzedAt(value) {
  if (!value) return null;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return null;
  return date.toLocaleString("en-IN", {
    day: "numeric",
    month: "short",
    year: "numeric",
    hour: "numeric",
    minute: "2-digit",
  });
}

function OpportunityMetric({ score }) {
  return (
    <article className="td-ai-metric td-ai-metric--score">
      <span className="td-ai-metric__label">Opportunity score</span>
      <strong>{score}<small> / 100</small></strong>
      <div
        className="td-ai-score-track"
        role="progressbar"
        aria-label="Opportunity score"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={Math.max(0, Math.min(100, score))}
        style={{ "--td-score-value": `${Math.max(0, Math.min(100, score))}%` }}
      >
        <span />
      </div>
    </article>
  );
}

export default function AIAnalysisPanel({
  tender,
  analysis,
  analysisError = "",
  analyzing = false,
  onAnalyze,
  analysisVersion = 0,
}) {
  const source = getAnalysisSource(analysis);
  const opportunityScore = getNumericMetric(analysis?.opportunityScore);
  const winProbability = getNumericMetric(analysis?.winProbability);
  const riskLevel = analysis?.riskLevel;
  const hasRiskAssessment = Boolean(
    riskLevel && !["unknown", "not assessed", "not available"].includes(String(riskLevel).trim().toLowerCase()),
  );
  const riskFactors = Array.isArray(analysis?.riskFactors) ? analysis.riskFactors : [];
  const eligibility = Array.isArray(analysis?.eligibilityRequirements) ? analysis.eligibilityRequirements : [];
  const documents = Array.isArray(analysis?.requiredDocuments) ? analysis.requiredDocuments : [];
  const deadlines = Array.isArray(analysis?.importantDeadlines) ? analysis.importantDeadlines : [];
  const actions = Array.isArray(analysis?.recommendedActions) ? analysis.recommendedActions : [];
  const recommendation = analysis?.recommendation;
  const hasExplanation = Boolean(
    analysis?.summary || riskFactors.length || eligibility.length || deadlines.length,
  );
  const analyzedAt = formatAnalyzedAt(analysis?.analyzedAt);

  return (
    <section className="ai-analysis-panel td-ai-analyst" aria-labelledby="td-ai-title">
      <header className="td-ai-header">
        <div className="td-ai-header__copy">
          <span className="td-kicker"><BrainCircuit size={15} /> AI tender intelligence</span>
          <h2 id="td-ai-title">Make a better-informed bid decision</h2>
          <p>AI-powered analysis of this tender to help evaluate eligibility, risk, and bid potential.</p>
        </div>
        <button
          className="td-button td-button--secondary"
          type="button"
          onClick={onAnalyze}
          disabled={analyzing || !onAnalyze}
        >
          <RefreshCw className={analyzing ? "td-refresh-icon is-spinning" : ""} size={16} />
          {analyzing ? "Analyzing..." : analysis ? "Refresh analysis" : "Analyze with AI"}
        </button>
      </header>

      {source && (
        <div className={`td-ai-provenance ${analysis?.fallbackUsed ? "td-ai-provenance--fallback" : ""}`} role="status">
          <div className="td-ai-provenance__label">
            <span className="td-ai-source-dot" />
            <strong>{source.label}</strong>
            {analysis?.cacheHit && <span className="td-ai-cache-label">Saved result</span>}
          </div>
          {source.explanation && <p>{source.explanation}</p>}
          {analyzedAt && <time dateTime={analysis.analyzedAt}>Updated {analyzedAt}</time>}
        </div>
      )}

      {analysisError && <p className="td-inline-error" role="alert">{analysisError}</p>}

      {analyzing && (
        <div className="td-analysis-loading" role="status" aria-live="polite">
          <span className="td-analysis-spinner" aria-hidden="true" />
          <div>
            <strong>Analyzing tender information</strong>
            <p>
              Reviewing the available tender details, eligibility, documents, deadlines, and risk signals.
              No interim scores or completed steps are displayed.
            </p>
          </div>
          <div className="td-analysis-loading__topics" aria-hidden="true">
            <span>Tender facts</span><span>Eligibility</span><span>Documents</span><span>Risk</span><span>Deadlines</span>
          </div>
        </div>
      )}

      {analysis && (
        <>
          {(opportunityScore !== null || hasRiskAssessment || recommendation || winProbability !== null) && (
            <section className="td-ai-snapshot" aria-labelledby="td-ai-snapshot-title" key={`snapshot-${analysisVersion}`}>
              <div className="td-ai-subhead">
                <div>
                  <span className="td-kicker">Opportunity snapshot</span>
                  <h3 id="td-ai-snapshot-title">What the analysis returned</h3>
                </div>
              </div>
              <div className="td-ai-metrics">
                {opportunityScore !== null && <OpportunityMetric score={opportunityScore} />}
                {hasRiskAssessment && (
                  <article className="td-ai-metric">
                    <span className="td-ai-metric__label">Overall risk</span>
                    <RiskBadge level={riskLevel} />
                  </article>
                )}
                {recommendation && (
                  <article className="td-ai-metric td-ai-metric--recommendation">
                    <span className="td-ai-metric__label">Recommendation</span>
                    <strong>{recommendation}</strong>
                  </article>
                )}
                {winProbability !== null && (
                  <article className="td-ai-metric">
                    <span className="td-ai-metric__label">Win probability</span>
                    <strong>{winProbability}<small>%</small></strong>
                  </article>
                )}
              </div>
            </section>
          )}

          <AISummaryCard analysis={analysis} key={`summary-${analysisVersion}`} />

          <div className="td-ai-grid">
            <section className="td-ai-block td-ai-risk" key={`risks-${analysisVersion}`}>
              <div className="td-ai-block__heading">
                <div>
                  <span className="td-kicker">Risk intelligence</span>
                  <h3>Key risks</h3>
                </div>
                {hasRiskAssessment && <RiskBadge level={riskLevel} />}
              </div>
              {riskFactors.length ? (
                <ul className="td-ai-signal-list">
                  {riskFactors.map((risk, index) => (
                    <li key={`${risk}-${index}`}><AlertTriangle size={16} /><span>{risk}</span></li>
                  ))}
                </ul>
              ) : (
                <p className="td-ai-empty-copy">
                  No risk factors were returned. This is not confirmation that the tender is risk-free.
                </p>
              )}
            </section>

            <section className="td-ai-block td-ai-deadlines" key={`deadlines-${analysisVersion}`}>
              <div className="td-ai-block__heading">
                <div>
                  <span className="td-kicker">Deadline intelligence</span>
                  <h3>Dates in the analysis</h3>
                </div>
                <CalendarClock size={18} />
              </div>
              {deadlines.length ? (
                <ul className="td-ai-signal-list">
                  {deadlines.map((deadline, index) => (
                    <li key={`${deadline}-${index}`}><CalendarClock size={16} /><span>{deadline}</span></li>
                  ))}
                </ul>
              ) : (
                <p className="td-ai-empty-copy">
                  No additional deadlines were returned by the analysis. The official submission deadline is shown in tender facts.
                </p>
              )}
            </section>
          </div>

          <div className="td-ai-checklists">
            <EligibilityChecklist requirements={eligibility} />
            <RequiredDocumentsCard documents={documents} />
          </div>

          <section className="td-ai-recommendation" key={`recommendation-${analysisVersion}`}>
            <div className="td-ai-block__heading">
              <div>
                <span className="td-kicker"><Sparkles size={14} /> AI recommendation</span>
                <h3>Bid recommendation</h3>
              </div>
            </div>
            {recommendation
              ? <p className="td-ai-recommendation__text">{recommendation}</p>
              : <p className="td-ai-empty-copy">No recommendation was returned by the analysis.</p>}

            {hasExplanation && recommendation && (
              <details className="td-ai-reasoning">
                <summary>Why this recommendation?</summary>
                <div className="td-ai-reasoning__content">
                  <p>
                    The analysis response does not provide weighted score factors or source citations.
                    The following details are the structured signals it returned.
                  </p>
                  {analysis.summary && <div><h4>Analysis summary</h4><p>{analysis.summary}</p></div>}
                  {riskFactors.length > 0 && (
                    <div><h4>Risk factors</h4><ul>{riskFactors.map((item, index) => <li key={`${item}-${index}`}>{item}</li>)}</ul></div>
                  )}
                  {eligibility.length > 0 && (
                    <div><h4>Eligibility requirements</h4><ul>{eligibility.map((item, index) => <li key={`${item}-${index}`}>{item}</li>)}</ul></div>
                  )}
                  {deadlines.length > 0 && (
                    <div><h4>Important deadlines</h4><ul>{deadlines.map((item, index) => <li key={`${item}-${index}`}>{item}</li>)}</ul></div>
                  )}
                </div>
              </details>
            )}
          </section>

          <section className="td-ai-actions">
            <div className="td-ai-block__heading">
              <div>
                <span className="td-kicker">Next steps</span>
                <h3>Recommended actions</h3>
              </div>
              <ArrowUpRight size={18} />
            </div>
            {actions.length ? (
              <ol>
                {actions.map((action, index) => <li key={`${action}-${index}`}><span>{String(index + 1).padStart(2, "0")}</span>{action}</li>)}
              </ol>
            ) : <p className="td-ai-empty-copy">No specific actions were returned by the analysis.</p>}
          </section>
        </>
      )}

      {!analysis && !analyzing && (
        <div className="td-ai-no-result">
          <Info size={18} />
          <p>No AI analysis is available yet. Run an analysis to see the metrics and insights returned for this tender.</p>
        </div>
      )}

      <TenderChatBot tenderId={tender?.id} />
    </section>
  );
}
