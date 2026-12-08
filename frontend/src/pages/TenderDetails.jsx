import { useEffect, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import {
  ArrowLeft,
  ArrowUpRight,
  BellPlus,
  Bookmark,
  Building2,
  CalendarClock,
  CalendarDays,
  CircleDollarSign,
  ExternalLink,
  FileCheck2,
  FileText,
  MapPin,
  Phone,
  ShieldAlert,
  Sparkles,
  Tags,
  Upload,
} from "lucide-react";
import AIAnalysisPanel from "../components/AIAnalysisPanel";
import RecommendationCard from "../components/RecommendationCard";
import RiskBadge from "../components/RiskBadge";
import BidSubmissionForm from "../components/tenders/BidSubmissionForm";
import {
  analyzeTenderWithAi,
  createAlert,
  getTender,
  getTenderAiAnalysis,
  getTenderRecommendations,
  saveTender,
  getTenderDocuments,
  uploadTenderDocument,
  deleteTenderDocument,
  downloadTenderDocument,
  publishTenderById,
  closeTenderById,
  getMyTenders,
} from "../api/tenders";
import { useAuth } from "../context/useAuth";
import "./TenderPages.css";
import "./TenderMarketplace.css";
import "./TenderDetailsRedesign.css";

const aiProviderLabels = {
  gemini: "Gemini",
  openrouter: "OpenRouter",
  openai: "OpenAI",
};

function hasValue(value) {
  return value !== undefined && value !== null && String(value).trim() !== "" && String(value).trim() !== "Not specified";
}

function formatDate(value) {
  if (!hasValue(value)) return "Not specified";

  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;

  return date.toLocaleDateString("en-IN", {
    day: "numeric",
    month: "short",
    year: "numeric",
  });
}

function formatAmount(tender) {
  if (hasValue(tender.amount)) return tender.amount;
  const amountValue = Number(tender.amountValue);
  if (!Number.isFinite(amountValue) || amountValue <= 0) return "Not specified";

  return new Intl.NumberFormat("en-IN", {
    style: "currency",
    currency: "INR",
    maximumFractionDigits: 0,
  }).format(amountValue);
}

function formatScore(value) {
  if (!hasValue(value)) return null;
  const score = Number(String(value).replace("%", "").trim());
  return Number.isFinite(score) ? `${score}%` : null;
}

function getLocalDateKey(value) {
  if (!hasValue(value)) return null;
  const dateOnly = String(value).match(/^(\d{4})-(\d{2})-(\d{2})/);
  if (dateOnly) {
    return Date.UTC(Number(dateOnly[1]), Number(dateOnly[2]) - 1, Number(dateOnly[3]));
  }

  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return null;
  return Date.UTC(date.getFullYear(), date.getMonth(), date.getDate());
}

function getDeadlineState(value) {
  const deadlineKey = getLocalDateKey(value);
  if (deadlineKey === null) {
    return { state: "unknown", label: hasValue(value) ? "Date needs verification" : "No deadline provided" };
  }

  const today = new Date();
  const todayKey = Date.UTC(today.getFullYear(), today.getMonth(), today.getDate());
  const daysRemaining = Math.round((deadlineKey - todayKey) / 86400000);
  if (daysRemaining < 0) return { state: "passed", label: "Deadline passed" };
  if (daysRemaining === 0) return { state: "urgent", label: "Due today" };
  if (daysRemaining <= 3) return { state: "urgent", label: `${daysRemaining} ${daysRemaining === 1 ? "day" : "days"} remaining` };
  if (daysRemaining <= 7) return { state: "high", label: `${daysRemaining} days remaining` };
  if (daysRemaining <= 30) return { state: "approaching", label: `${daysRemaining} days remaining` };
  return { state: "upcoming", label: `${daysRemaining} days remaining` };
}

function DetailFact({ icon: Icon, label, value, emphasis = false }) {
  return (
    <article className={`td-fact ${emphasis ? "td-fact--emphasis" : ""}`}>
      <span className="td-fact__icon"><Icon size={18} /></span>
      <div>
        <span className="td-fact__label">{label}</span>
        <strong>{value}</strong>
      </div>
    </article>
  );
}

function DeadlineFact({ deadline }) {
  const deadlineState = getDeadlineState(deadline);

  return (
    <article className={`td-fact td-fact--emphasis td-fact--deadline td-deadline--${deadlineState.state}`}>
      <span className="td-fact__icon"><CalendarClock size={18} /></span>
      <div>
        <span className="td-fact__label">Submission deadline</span>
        <strong>{formatDate(deadline)}</strong>
        <span className="td-deadline__urgency">{deadlineState.label}</span>
      </div>
    </article>
  );
}

export default function TenderDetails() {
  const { id } = useParams();
  const navigate = useNavigate();
  const { isAdmin } = useAuth();
  const [tender, setTender] = useState(null);
  const [analysis, setAnalysis] = useState(null);
  const [recommendation, setRecommendation] = useState(null);
  const [status, setStatus] = useState("");
  const [error, setError] = useState("");
  const [analysisError, setAnalysisError] = useState("");
  const [recommendationError, setRecommendationError] = useState("");
  const [loading, setLoading] = useState(true);
  const [analyzing, setAnalyzing] = useState(false);
  const [analysisVersion, setAnalysisVersion] = useState(0);
  const [officialDocuments, setOfficialDocuments] = useState([]);
  const [documentUploading, setDocumentUploading] = useState(false);
  const [canManageTender, setCanManageTender] = useState(false);

  useEffect(() => {
    let mounted = true;

    async function loadTender() {
      setLoading(true);
      setTender(null);
      setAnalysis(null);
      setRecommendation(null);
      setStatus("");
      setError("");
      setAnalysisError("");
      setRecommendationError("");

      try {
        const tenderData = await getTender(id);
        if (!mounted) return;
        setTender(tenderData);

        const [documentResult, ownedResult] = await Promise.allSettled([
          getTenderDocuments(id),
          getMyTenders(),
        ]);
        if (!mounted) return;
        if (documentResult.status === "fulfilled") setOfficialDocuments(documentResult.value);
        if (ownedResult.status === "fulfilled") {
          setCanManageTender(isAdmin || ownedResult.value.some((owned) => String(owned.id) === String(id)));
        } else {
          setCanManageTender(isAdmin);
        }

        const [analysisResult, recommendationsResult] = await Promise.allSettled([
          getTenderAiAnalysis(id),
          getTenderRecommendations({ recentTenderIds: [id], keywords: tenderData.category, limit: 1 }),
        ]);

        if (!mounted) return;
        if (analysisResult.status === "fulfilled") setAnalysis(analysisResult.value);
        if (analysisResult.status === "rejected") {
          setAnalysisError("AI analysis is temporarily unavailable. Showing the available tender information.");
        }

        if (recommendationsResult.status === "fulfilled") {
          setRecommendation(recommendationsResult.value[0] || null);
        } else {
          setRecommendationError("Tailored recommendations could not be loaded.");
        }
      } catch {
        if (mounted) {
          setError("We could not find this tender. It may have been removed or is temporarily unavailable.");
        }
      } finally {
        if (mounted) setLoading(false);
      }
    }

    loadTender();
    return () => {
      mounted = false;
    };
  }, [id, isAdmin]);

  const handleSaveTender = async () => {
    setStatus("Saving tender...");
    try {
      await saveTender(id);
      setStatus("Tender saved to your workspace.");
    } catch {
      setStatus("Unable to save this tender right now.");
    }
  };

  const handleCreateAlert = async () => {
    setStatus("Creating alert...");
    try {
      await createAlert({
        name: `${tender?.category || "Tender"} alert`,
        keywords: tender?.title || tender?.category || "",
        category: tender?.category || "",
        location: tender?.location || "",
        minOpportunityScore: analysis?.opportunityScore ?? 70,
        riskLevel: analysis?.riskLevel || "",
      });
      setStatus("Alert created for matching tenders.");
    } catch {
      setStatus("Unable to create an alert right now.");
    }
  };

  const handleAnalyze = async () => {
    setAnalyzing(true);
    setAnalysisError("");
    try {
      const result = await analyzeTenderWithAi(id);
      setAnalysis(result);
      setAnalysisVersion((version) => version + 1);
      setStatus("AI analysis refreshed.");
    } catch {
      setAnalysisError("AI analysis is temporarily unavailable. Showing the available tender information.");
    } finally {
      setAnalyzing(false);
    }
  };

  const refreshDocuments = async () => {
    try {
      setOfficialDocuments(await getTenderDocuments(id));
    } catch {
      setStatus("Unable to load tender documents.");
    }
  };

  const handleDocumentUpload = async (event) => {
    const file = event.target.files?.[0];
    if (!file) return;
    setDocumentUploading(true);
    try {
      await uploadTenderDocument(id, file);
      await refreshDocuments();
      setStatus("Tender document uploaded.");
    } catch (uploadError) {
      setStatus(uploadError.message || "Unable to upload this document.");
    } finally {
      setDocumentUploading(false);
      event.target.value = "";
    }
  };

  const handleDocumentDelete = async (documentId) => {
    if (!window.confirm("Delete this tender document?")) return;
    try {
      await deleteTenderDocument(id, documentId);
      await refreshDocuments();
      setStatus("Tender document deleted.");
    } catch (deleteError) {
      setStatus(deleteError.message || "Unable to delete this document.");
    }
  };

  const handlePublish = async () => {
    try {
      const updated = await publishTenderById(id);
      setTender(updated);
      setStatus("Tender published.");
    } catch (publishError) {
      setStatus(publishError.message || "Unable to publish this tender.");
    }
  };

  const handleClose = async () => {
    if (!window.confirm("Close this tender? It will no longer accept bids.")) return;
    try {
      const updated = await closeTenderById(id);
      setTender(updated);
      setStatus("Tender closed.");
    } catch (closeError) {
      setStatus(closeError.message || "Unable to close this tender.");
    }
  };

  if (!tender) {
    return (
      <main className="tender-page tender-detail-page tender-details">
        <div className="td-shell">
          <section className="td-empty-state" role={loading ? "status" : "alert"}>
            <span className="td-kicker">Tender intelligence</span>
            <h1>{loading ? "Loading tender details..." : error}</h1>
            <p>{loading ? "Retrieving the tender record and its latest intelligence." : "Check the tender link or return to the marketplace."}</p>
            <button className="td-button td-button--secondary" type="button" onClick={() => navigate(-1)}>
              <ArrowLeft size={17} /> Go back
            </button>
          </section>
        </div>
      </main>
    );
  }

  const opportunityScore = formatScore(analysis?.opportunityScore);
  const winProbability = formatScore(analysis?.winProbability);
  const riskLevel = analysis?.riskLevel;
  const hasRiskAssessment = Boolean(
    riskLevel && !["unknown", "not assessed", "not available"].includes(String(riskLevel).trim().toLowerCase()),
  );
  const recommendationText = analysis?.recommendation;
  const analysisProvider = String(analysis?.provider || "").toLowerCase();
  const analysisProviderLabel = aiProviderLabels[analysisProvider] || analysis?.provider;
  let decisionSourceLabel = "";
  if (analysis?.fallbackUsed || analysisProvider === "deterministic") {
    if (analysisProvider === "deterministic") {
      decisionSourceLabel = "Rules-based fallback";
    } else {
      decisionSourceLabel = analysisProviderLabel ? `Fallback · ${analysisProviderLabel}` : "Fallback assessment";
    }
  }
  const hasDecisionMetric = Boolean(opportunityScore || winProbability || hasRiskAssessment || recommendationText);
  const isOpenStatus = /^(open|active|published)$/i.test(String(tender.status || ""));
  const eligibility = Array.isArray(tender.eligibility) ? tender.eligibility : [];
  const documents = Array.isArray(tender.documents) ? tender.documents : [];
  const recommendedActions = Array.isArray(analysis?.recommendedActions) ? analysis.recommendedActions : [];

  return (
    <main className="tender-page tender-detail-page tender-details">
      <div className="td-shell">
        <div className="td-topline">
          <nav className="tender-breadcrumb" aria-label="Breadcrumb">
            <ol>
              <li><Link to="/dashboard">Workspace</Link></li>
              <li><Link to="/tenders">Tender marketplace</Link></li>
              <li aria-current="page">{tender.referenceNo || `Tender ${id}`}</li>
            </ol>
          </nav>
          <button className="td-back-link" type="button" onClick={() => navigate(-1)}>
            <ArrowLeft size={16} /> Back
          </button>
        </div>

        <header className="td-hero">
          <div className="td-hero__main">
            <div className="td-label-row">
              <span className="td-kicker"><Sparkles size={14} /> Tender intelligence</span>
              {hasValue(tender.status) && (
                <span className={`td-status ${isOpenStatus ? "td-status--open" : ""}`}>{tender.status}</span>
              )}
              {hasValue(tender.referenceNo) && <span className="td-reference">{tender.referenceNo}</span>}
            </div>
            <h1>{tender.title}</h1>
            <div className="td-publisher">
              <span className="td-publisher__icon"><Building2 size={18} /></span>
              <div>
                <span>Published by</span>
                <strong>{tender.organization}</strong>
              </div>
              {hasValue(tender.buyerType) && <span className="td-buyer-type">{tender.buyerType}</span>}
            </div>
            <div className="td-actions">
              <button className="td-button td-button--primary" type="button" onClick={handleAnalyze} disabled={analyzing}>
                <Sparkles size={17} /> {analyzing ? "Analyzing…" : "Analyze with AI"}
              </button>
              <button className="td-button td-button--secondary" type="button" onClick={handleSaveTender}>
                <Bookmark size={16} /> Save tender
              </button>
              <button className="td-button td-button--quiet" type="button" onClick={handleCreateAlert}>
                <BellPlus size={16} /> Create alert
              </button>
              {tender.submissionMode === "EXTERNAL_LINK" && hasValue(tender.officialUrl) && (
                <a className="td-button td-button--quiet" href={tender.officialUrl} target="_blank" rel="noreferrer">
                  Official portal <ArrowUpRight size={16} />
                </a>
              )}
              {canManageTender && (
                <button className="td-button td-button--quiet" type="button" onClick={() => navigate(`/tenders/${id}/edit`)}>
                  Edit tender
                </button>
              )}
              {canManageTender && String(tender.status).toUpperCase() === "DRAFT" && (
                <button className="td-button td-button--secondary" type="button" onClick={handlePublish}>Publish</button>
              )}
              {canManageTender && !["CLOSED"].includes(String(tender.status).toUpperCase()) && (
                <button className="td-button td-button--quiet" type="button" onClick={handleClose}>Close tender</button>
              )}
            </div>
            {status && <p className="td-feedback" role="status">{status}</p>}
          </div>
          <aside className="td-hero__decision" aria-label="AI decision snapshot">
            <div className="td-decision__heading"><span><Sparkles size={15} /> AI assessment</span></div>
            {decisionSourceLabel && <span className="td-decision__source">{decisionSourceLabel}</span>}
            {opportunityScore && (
              <div className="td-score">
                <strong>{opportunityScore.replace("%", "")}<small> / 100</small></strong>
                <span>Opportunity score</span>
              </div>
            )}
            {winProbability && (
              <div className="td-decision__metric">
                <span>Win probability</span>
                <strong>{winProbability}</strong>
              </div>
            )}
            {hasRiskAssessment && (
              <div className="td-decision__risk">
                <ShieldAlert size={16} />
                <span>Overall risk</span>
                <RiskBadge level={riskLevel} />
              </div>
            )}
            {recommendationText && <p className="td-decision__recommendation">{recommendationText}</p>}
            {!hasDecisionMetric && (
              <p className="td-decision__hint">
                {analysis
                  ? "No score, risk level, or recommendation was returned by the analysis."
                  : "Run an analysis to see the metrics returned for this tender."}
              </p>
            )}
          </aside>
        </header>

        <section className="td-facts" aria-label="Official tender information">
          <DetailFact icon={CircleDollarSign} label="Estimated value" value={formatAmount(tender)} emphasis />
          <DeadlineFact deadline={tender.deadline} />
          <DetailFact icon={Tags} label="Category" value={hasValue(tender.category) ? tender.category : "Not specified"} />
          <DetailFact icon={MapPin} label="Location" value={hasValue(tender.location) ? tender.location : "Not specified"} />
        </section>

        <nav className="td-section-nav" aria-label="Tender detail sections">
          <a href="#overview">Overview</a>
          <a href="#requirements">Eligibility & documents</a>
          <a href="#official-documents">Official PDFs</a>
          <a href="#ai-analysis">AI analysis & chat</a>
          <a href="#response">Respond to tender</a>
        </nav>

        <div className="td-workspace">
          <div className="td-main-column">
            <section className="td-panel" id="overview">
              <div className="td-section-heading">
                <div>
                  <span className="td-kicker">Official tender information</span>
                  <h2>Tender overview</h2>
                </div>
                <FileText size={19} />
              </div>
              <p className="td-source-note">Details below are from the tender listing, not AI interpretation.</p>
              <p className="td-overview-copy">
                {hasValue(tender.description) && tender.description !== "No description available."
                  ? tender.description
                  : "No tender description was provided in the available record."}
              </p>
              <div className="td-overview-meta">
                {hasValue(tender.publishedDate) && (
                  <div><CalendarDays size={16} /><span>Published</span><strong>{formatDate(tender.publishedDate)}</strong></div>
                )}
                {hasValue(tender.bidOpeningDate) && (
                  <div><CalendarClock size={16} /><span>Bid opening</span><strong>{formatDate(tender.bidOpeningDate)}</strong></div>
                )}
                {hasValue(tender.tenderFee) && tender.tenderFee !== "Not specified" && (
                  <div><CircleDollarSign size={16} /><span>Tender fee</span><strong>{tender.tenderFee}</strong></div>
                )}
                {hasValue(tender.emd) && tender.emd !== "Not specified" && (
                  <div><ShieldAlert size={16} /><span>EMD / bid security</span><strong>{tender.emd}</strong></div>
                )}
              </div>
            </section>

            <section className="td-panel" id="requirements">
              <div className="td-section-heading">
                <div>
                  <span className="td-kicker">From the tender listing</span>
                  <h2>Eligibility & documents</h2>
                </div>
                <FileCheck2 size={19} />
              </div>
              <div className="td-requirements-grid">
                <div className="td-requirement-group">
                  <h3>Eligibility criteria <span>{eligibility.length}</span></h3>
                  {eligibility.length ? (
                    <ul>{eligibility.map((item, index) => <li key={`${item}-${index}`}>{item}</li>)}</ul>
                  ) : (
                    <p className="td-empty-copy">No eligibility criteria were included in this tender record.</p>
                  )}
                </div>
                <div className="td-requirement-group">
                  <h3>Required documents <span>{documents.length}</span></h3>
                  {documents.length ? (
                    <ul className="td-document-list">
                      {documents.map((item, index) => <li key={`${item}-${index}`}><FileText size={16} />{item}</li>)}
                    </ul>
                  ) : (
                    <p className="td-empty-copy">No document checklist was included in this tender record.</p>
                  )}
                </div>
              </div>
              <p className="td-qualification-note">
                Confirm each listed criterion against your organization’s credentials before deciding to bid.
              </p>
            </section>

            <section className="td-panel" id="official-documents">
              <div className="td-section-heading">
                <div>
                  <span className="td-kicker">Tender files</span>
                  <h2>Official Tender Documents</h2>
                </div>
                <FileText size={19} />
              </div>
              {canManageTender && (
                <label className="td-document-upload">
                  <Upload size={16} />
                  {documentUploading ? "Uploading..." : "Upload PDF"}
                  <input type="file" accept="application/pdf,.pdf" onChange={handleDocumentUpload} disabled={documentUploading} />
                </label>
              )}
              {officialDocuments.length ? (
                <div className="td-document-cards">
                  {officialDocuments.map((document) => {
                    const sizeMb = document.fileSize / (1024 * 1024);
                    const sizeLabel = sizeMb >= 1 ? `${sizeMb.toFixed(1)} MB` : `${Math.max(1, Math.round(document.fileSize / 1024))} KB`;
                    const statusLabel = document.extractionStatus === "EXTRACTED"
                      ? "Text extracted"
                      : document.extractionStatus === "NOT_TEXT_EXTRACTABLE"
                        ? "Text extraction unavailable"
                        : document.extractionStatus === "FAILED"
                          ? "Text extraction failed"
                          : "Processing";
                    return (
                      <article className="td-document-card" key={document.id}>
                        <FileText size={20} />
                        <div>
                          <strong>{document.fileName}</strong>
                          <span>{sizeLabel} · {statusLabel}</span>
                        </div>
                        <div className="td-document-actions">
                          <button type="button" onClick={() => downloadTenderDocument(id, document.id, document.fileName, true)}>Read</button>
                          <button type="button" onClick={() => downloadTenderDocument(id, document.id, document.fileName, false)}>Download</button>
                          {canManageTender && <button type="button" onClick={() => handleDocumentDelete(document.id)}>Delete</button>}
                        </div>
                      </article>
                    );
                  })}
                </div>
              ) : (
                <p className="td-empty-copy">No official tender documents have been uploaded.</p>
              )}
            </section>

            {(hasValue(tender.contact) || hasValue(tender.contactEmail) || hasValue(tender.contactPhone) || hasValue(tender.website)) && (
              <section className="td-panel td-contact-panel">
                <div className="td-section-heading">
                  <div>
                    <span className="td-kicker">Procurement contact</span>
                    <h2>Buyer information</h2>
                  </div>
                  <Building2 size={19} />
                </div>
                <div className="td-contact-grid">
                  {hasValue(tender.contactName) && <p><Building2 size={16} /><span>Contact</span><strong>{tender.contactName}</strong></p>}
                  {hasValue(tender.contact) && <p><Phone size={16} /><span>Details</span><strong>{tender.contact}</strong></p>}
                  {hasValue(tender.contactEmail) && <p><span>Email</span><a href={`mailto:${tender.contactEmail}`}>{tender.contactEmail}</a></p>}
                  {hasValue(tender.contactPhone) && <p><Phone size={16} /><span>Phone</span><a href={`tel:${tender.contactPhone}`}>{tender.contactPhone}</a></p>}
                  {hasValue(tender.website) && <p><ExternalLink size={16} /><span>Website</span><a href={tender.website} target="_blank" rel="noreferrer">Visit buyer website</a></p>}
                </div>
              </section>
            )}
          </div>

          <aside className="td-side-column">
            <section className="td-panel td-bid-guidance">
              <span className="td-kicker">Bid decision</span>
              <h2>Should you bid?</h2>
              {recommendationText
                ? <p>{recommendationText}</p>
                : <p className="td-empty-copy">{analysis ? "No recommendation was returned by the analysis." : "Analyze this tender to receive a bid recommendation."}</p>}
              {opportunityScore && (
                <div className="td-guidance-score">
                  <span>Opportunity score</span>
                  <strong>{opportunityScore}</strong>
                </div>
              )}
              {hasRiskAssessment && (
                <div className="td-guidance-risk">
                  <span>Risk level</span>
                  <RiskBadge level={riskLevel} />
                </div>
              )}
              <a className="td-text-link" href="#ai-analysis">Review AI analysis <ArrowUpRight size={15} /></a>
            </section>

            <section className="td-panel td-next-steps">
              <span className="td-kicker">AI-returned actions</span>
              <h2>Your next step</h2>
              {recommendedActions[0]
                ? <p>{recommendedActions[0]}</p>
                : <p className="td-empty-copy">{analysis ? "No specific next action was returned by the analysis." : "Analyze this tender to receive a suggested next step."}</p>}
              <a className="td-text-link" href="#ai-analysis">See all recommended actions <ArrowUpRight size={15} /></a>
            </section>
          </aside>
        </div>

        <section className="td-panel td-ai-section" id="ai-analysis">
          <AIAnalysisPanel
            tender={tender}
            analysis={analysis}
            analysisError={analysisError}
            analyzing={analyzing}
            onAnalyze={handleAnalyze}
            analysisVersion={analysisVersion}
          />
        </section>

        <section className="td-panel td-response-section" id="response">
          <div className="td-section-heading">
            <div>
              <span className="td-kicker">Take action</span>
              <h2>Respond to this tender</h2>
              <p>Use the supported submission channel for this listing.</p>
            </div>
            <ArrowUpRight size={19} />
          </div>
          {tender.submissionMode === "PLATFORM" ? (
            <BidSubmissionForm tender={tender} />
          ) : tender.submissionMode === "EXTERNAL_LINK" && hasValue(tender.officialUrl) ? (
            <div className="td-response-callout">
              <p>Bid submission is handled by {tender.organization}. Continue to its official tender portal.</p>
              <a className="td-button td-button--primary" href={tender.officialUrl} target="_blank" rel="noreferrer">
                Open official tender portal <ExternalLink size={16} />
              </a>
            </div>
          ) : (
            <p className="td-empty-copy">
              This listing does not accept bids on NexTender. Contact {tender.organization} for official submission instructions.
            </p>
          )}
        </section>

        {(recommendation || recommendationError) && (
          <section className="td-recommendation-section">
            <div className="td-section-heading">
              <div>
                <span className="td-kicker">For your workspace</span>
                <h2>Another opportunity to consider</h2>
              </div>
            </div>
            {recommendationError ? (
              <p className="td-empty-copy" role="status">{recommendationError}</p>
            ) : (
              <RecommendationCard recommendation={recommendation} />
            )}
          </section>
        )}
      </div>
    </main>
  );
}
