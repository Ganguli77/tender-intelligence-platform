import { useEffect, useState } from "react";
import { Link, useLocation } from "react-router-dom";
import { ArrowUpRight, BellRing, BriefcaseBusiness, Check, FileDown, FilePlus2, Inbox, X } from "lucide-react";
import {
  downloadBidDocument,
  getBidPermissionRequests,
  getMyTenders,
  getTenderSubmissions,
  reviewBidPermissionRequest,
  updateBidSubmissionStatus,
} from "../api/tenders";
import "./TenderPublishing.css";

function formatDate(value) {
  return value ? new Date(value).toLocaleDateString("en-IN", { day: "2-digit", month: "short", year: "numeric" }) : "No deadline";
}

function canApprovePermission(tender) {
  const status = String(tender.status || "").trim().toUpperCase();
  if (status === "DRAFT" || status === "CLOSED") return false;
  if (!tender.deadline || tender.deadline === "Not specified") return true;
  const deadline = new Date(`${tender.deadline}T00:00:00`);
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  return Number.isNaN(deadline.getTime()) || deadline >= today;
}

export default function MyTenders() {
  const location = useLocation();
  const [tenders, setTenders] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [openTenderId, setOpenTenderId] = useState(null);
  const [openRequestsTenderId, setOpenRequestsTenderId] = useState(() => {
    const searchParams = new URLSearchParams(location.search);
    const tenderId = searchParams.get("tenderId")?.trim();
    return searchParams.get("section") === "permission-requests" && tenderId ? tenderId : null;
  });
  const [downloadError, setDownloadError] = useState("");
  const [permissionError, setPermissionError] = useState("");
  const [permissionActionId, setPermissionActionId] = useState(null);
  const [bidStatusActionId, setBidStatusActionId] = useState(null);
  const [bidStatusError, setBidStatusError] = useState("");
  const [bidStatusSuccessId, setBidStatusSuccessId] = useState(null);

  useEffect(() => {
    let active = true;
    async function loadWorkspace() {
      setLoading(true);
      setError("");
      try {
        const ownTenders = await getMyTenders();
        const withSubmissions = await Promise.all(ownTenders.map(async (tender) => {
          if (tender.submissionMode !== "PLATFORM") {
            return { ...tender, submissions: [], permissionRequests: [] };
          }
          let permissionRequests = [];
          let permissionRequestError = "";
          try {
            permissionRequests = await getBidPermissionRequests(tender.id);
          } catch (requestError) {
            permissionRequestError = requestError.message || "Unable to load permission requests.";
          }
          try {
            return {
              ...tender,
              submissions: await getTenderSubmissions(tender.id),
              permissionRequests,
              permissionRequestError,
            };
          } catch {
            return { ...tender, submissions: [], permissionRequests, permissionRequestError };
          }
        }));
        if (active) setTenders(withSubmissions);
      } catch (loadError) {
        if (active) setError(loadError.message || "Unable to load your tenders.");
      } finally {
        if (active) setLoading(false);
      }
    }
    loadWorkspace();
    return () => { active = false; };
  }, []);

  const handleDownload = async (tenderId, submission, document) => {
    setDownloadError("");
    try {
      await downloadBidDocument(tenderId, submission.id, document.id, document.fileName);
    } catch (error) {
      setDownloadError(error.message || "Unable to download the document.");
    }
  };

  const handlePermissionReview = async (tenderId, requestId, decision) => {
    setPermissionError("");
    setPermissionActionId(requestId);
    try {
      const updatedRequest = await reviewBidPermissionRequest(tenderId, requestId, decision);
      setTenders((current) => current.map((tender) => tender.id !== tenderId ? tender : {
        ...tender,
        permissionRequests: tender.permissionRequests.map((request) =>
          request.id === requestId ? updatedRequest : request
        ),
      }));
    } catch (reviewError) {
      setPermissionError(reviewError.message || "Unable to update this permission request.");
    } finally {
      setPermissionActionId(null);
    }
  };

  const handleBidStatusUpdate = async (tenderId, submissionId, status) => {
    if (bidStatusActionId !== null) return;
    setBidStatusError("");
    setBidStatusSuccessId(null);
    setBidStatusActionId(submissionId);
    try {
      const updatedSubmission = await updateBidSubmissionStatus(tenderId, submissionId, status);
      setTenders((current) => current.map((tender) => tender.id !== tenderId ? tender : {
        ...tender,
        submissions: tender.submissions.map((submission) =>
          submission.id === submissionId ? { ...submission, ...updatedSubmission } : submission
        ),
      }));
      setBidStatusSuccessId(submissionId);
    } catch (updateError) {
      setBidStatusError(updateError.message || "Unable to update this bid status.");
    } finally {
      setBidStatusActionId(null);
    }
  };

  return (
    <main className="tender-publishing-page organizer-workspace">
      <header className="publishing-heading organizer-heading">
        <span>ORGANIZER WORKSPACE</span>
        <h1>My tenders</h1>
        <p>Manage the opportunities you publish and review supplier responses.</p>
        {location.state?.notice ? <p className={location.state.noticeType === "error" ? "publishing-error" : "workspace-notice"} role={location.state.noticeType === "error" ? "alert" : "status"}>{location.state.notice}</p> : null}
      </header>

      <div className="workspace-toolbar"><span><BriefcaseBusiness size={17} /> {tenders.length} published {tenders.length === 1 ? "tender" : "tenders"}</span><Link to="/tenders/add"><FilePlus2 size={17} /> Publish tender</Link></div>
      {error ? <p className="publishing-error" role="alert">{error}</p> : null}
      {downloadError ? <p className="publishing-error" role="alert">{downloadError}</p> : null}
      {permissionError ? <p className="publishing-error" role="alert">{permissionError}</p> : null}
      {bidStatusError ? <p className="publishing-error" role="alert">{bidStatusError}</p> : null}
      {loading ? <p className="workspace-empty">Loading your tenders...</p> : null}
      {!loading && !error && tenders.length === 0 ? (
        <section className="workspace-empty"><Inbox size={30} /><h2>No tenders published yet</h2><p>Publish your first opportunity to let suppliers find and respond to it.</p><Link to="/tenders/add">Create a tender</Link></section>
      ) : null}

      <section className="workspace-tender-list" aria-label="Published tenders">
        {tenders.map((tender) => (
          <article className="workspace-tender" key={tender.id}>
            <div className="workspace-tender-main">
              <div><span className="workspace-category">{tender.category}</span><h2>{tender.title}</h2><p>{tender.organization} · {tender.location}</p></div>
              <div className="workspace-tender-meta"><span>Deadline <strong>{formatDate(tender.deadline)}</strong></span><span>Response route <strong>{tender.submissionMode === "PLATFORM" ? "NexTender" : tender.submissionMode === "EXTERNAL_LINK" ? "Official portal" : "Contact organizer"}</strong></span></div>
            </div>
            <div className="workspace-tender-actions">
              <Link to={`/tenders/${tender.id}`}>View listing <ArrowUpRight size={16} /></Link>
              {tender.submissionMode === "PLATFORM" ? <button type="button" onClick={() => setOpenTenderId(openTenderId === tender.id ? null : tender.id)}><Inbox size={16} /> {tender.submissions.length} submissions</button> : null}
              {tender.submissionMode === "PLATFORM" ? <button type="button" onClick={() => setOpenRequestsTenderId(String(openRequestsTenderId) === String(tender.id) ? null : tender.id)}><BellRing size={16} /> {tender.permissionRequests?.length || 0} permission requests</button> : null}
              {tender.submissionMode === "EXTERNAL_LINK" && tender.officialUrl ? <a href={tender.officialUrl} target="_blank" rel="noreferrer">Official portal <ArrowUpRight size={16} /></a> : null}
            </div>
            {openTenderId === tender.id ? (
              <div className="workspace-submissions">
                <h3><BellRing size={17} /> Supplier responses</h3>
                {!tender.submissions.length ? <p>No bids have been submitted for this tender yet.</p> : null}
                {tender.submissions.map((submission) => (
                  <section className="workspace-submission" key={submission.id}>
                    <div className="workspace-submission-heading"><div><strong>{submission.supplierOrganization}</strong><span>{submission.contactName} · {submission.contactEmail}</span></div><small>{formatDate(submission.submittedAt)}</small></div>
                    <p className="workspace-bid-status"><strong>Status:</strong> <span>{submission.status || "Submitted"}</span></p>
                    {submission.amountValue != null ? <p className="workspace-proposal-amount">Proposed amount: INR {Number(submission.amountValue).toLocaleString("en-IN")}</p> : null}
                    <p className="workspace-proposal">{submission.proposal}</p>
                    {submission.documents?.length ? <div className="workspace-documents">{submission.documents.map((document) => <button type="button" key={document.id} onClick={() => handleDownload(tender.id, submission, document)}><FileDown size={15} /> {document.fileName}</button>)}</div> : null}
                    {submission.status === "Submitted" ? (
                      <div className="workspace-review-actions">
                        <button type="button" disabled={bidStatusActionId !== null} onClick={() => handleBidStatusUpdate(tender.id, submission.id, "Under Review")}>Under Review</button>
                        <button type="button" disabled={bidStatusActionId !== null} onClick={() => handleBidStatusUpdate(tender.id, submission.id, "Accepted")}><Check size={15} /> Accept</button>
                        <button type="button" disabled={bidStatusActionId !== null} onClick={() => handleBidStatusUpdate(tender.id, submission.id, "Rejected")}><X size={15} /> Reject</button>
                        {bidStatusActionId === submission.id ? <small role="status">Updating status...</small> : null}
                      </div>
                    ) : null}
                    {submission.status === "Under Review" ? (
                      <div className="workspace-review-actions">
                        <button type="button" disabled={bidStatusActionId !== null} onClick={() => handleBidStatusUpdate(tender.id, submission.id, "Accepted")}><Check size={15} /> Accept</button>
                        <button type="button" disabled={bidStatusActionId !== null} onClick={() => handleBidStatusUpdate(tender.id, submission.id, "Rejected")}><X size={15} /> Reject</button>
                        {bidStatusActionId === submission.id ? <small role="status">Updating status...</small> : null}
                      </div>
                    ) : null}
                    {bidStatusSuccessId === submission.id ? <p className="workspace-status-success" role="status">Bid status updated and bidder notified.</p> : null}
                  </section>
                ))}
              </div>
            ) : null}
            {String(openRequestsTenderId) === String(tender.id) ? (
              <div className="workspace-submissions">
                <h3><BellRing size={17} /> Bid permission requests</h3>
                {tender.permissionRequestError ? <p className="publishing-error" role="alert">{tender.permissionRequestError}</p> : null}
                {!tender.permissionRequestError && !tender.permissionRequests?.length ? <p>No permission requests for this tender yet.</p> : null}
                {tender.permissionRequests?.map((request) => (
                  <section className="workspace-submission" key={request.id}>
                    <div className="workspace-submission-heading">
                      <div><strong>{request.requesterName || "Tender user"}</strong><span>{request.requesterEmail || "Account email unavailable"}</span></div>
                      <small>{request.status} · {formatDate(request.requestedAt)}</small>
                    </div>
                    {request.status === "PENDING" ? (
                      <div className="workspace-review-actions">
                        {canApprovePermission(tender) ? <button type="button" disabled={permissionActionId === request.id} onClick={() => handlePermissionReview(tender.id, request.id, "approve")}><Check size={15} /> Approve</button> : <small>Tender is closed or expired; approval is unavailable.</small>}
                        <button type="button" disabled={permissionActionId === request.id} onClick={() => handlePermissionReview(tender.id, request.id, "reject")}><X size={15} /> Reject</button>
                      </div>
                    ) : null}
                  </section>
                ))}
              </div>
            ) : null}
          </article>
        ))}
      </section>
    </main>
  );
}
