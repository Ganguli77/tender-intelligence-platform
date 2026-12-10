import { useEffect, useState } from "react";
import { FileUp, Send } from "lucide-react";
import {
  createBidPermissionRequest,
  getBidPermissionRequest,
  submitTenderBid,
} from "../../api/tenders";

export default function BidSubmissionForm({ tender }) {
  const [form, setForm] = useState({ supplierOrganization: "", contactName: "", contactEmail: "", amountValue: "", proposal: "" });
  const [files, setFiles] = useState([]);
  const [status, setStatus] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [permissionRequest, setPermissionRequest] = useState(null);
  const [permissionLoading, setPermissionLoading] = useState(true);
  const [permissionSubmitting, setPermissionSubmitting] = useState(false);
  const [permissionError, setPermissionError] = useState("");

  const update = (event) => setForm((current) => ({ ...current, [event.target.name]: event.target.value }));

  useEffect(() => {
    let active = true;
    getBidPermissionRequest(tender.id)
      .then((request) => { if (active) setPermissionRequest(request); })
      .catch((error) => { if (active) setPermissionError(error.message || "Unable to load bid permission status."); })
      .finally(() => { if (active) setPermissionLoading(false); });
    return () => { active = false; };
  }, [tender.id]);

  const tenderStatus = String(tender.status || "").trim().toUpperCase();
  const deadlineExpired = tender.deadline
    && tender.deadline !== "Not specified"
    && new Date(`${tender.deadline}T00:00:00`) < new Date(new Date().setHours(0, 0, 0, 0));
  const tenderClosed = tenderStatus === "DRAFT" || tenderStatus === "CLOSED" || deadlineExpired;

  const handleRequestPermission = async () => {
    setPermissionSubmitting(true);
    setPermissionError("");
    try {
      setPermissionRequest(await createBidPermissionRequest(tender.id));
    } catch (error) {
      try {
        const currentRequest = await getBidPermissionRequest(tender.id);
        if (currentRequest) {
          setPermissionRequest(currentRequest);
          setPermissionError("");
        } else {
          setPermissionError(error.message || "Unable to request permission to bid.");
        }
      } catch (refreshError) {
        setPermissionError(
          `${error.message || "Unable to request permission to bid."} ${refreshError.message || "Unable to refresh permission status."}`,
        );
      }
    } finally {
      setPermissionSubmitting(false);
    }
  };

  const retryPermissionStatus = async () => {
    setPermissionLoading(true);
    setPermissionError("");
    try {
      setPermissionRequest(await getBidPermissionRequest(tender.id));
    } catch (error) {
      setPermissionError(error.message || "Unable to load bid permission status.");
    } finally {
      setPermissionLoading(false);
    }
  };

  const handleSubmit = async (event) => {
    event.preventDefault();
    const formElement = event.currentTarget;
    setSubmitting(true);
    setStatus("");
    try {
      await submitTenderBid(tender.id, { ...form, amountValue: form.amountValue ? Number(form.amountValue) : null }, files);
      setStatus("Bid submitted. The tender organizer has been notified.");
      setFiles([]);
      setForm({ supplierOrganization: "", contactName: "", contactEmail: "", amountValue: "", proposal: "" });
      formElement.reset();
    } catch (error) {
      setStatus(error.message || "Unable to submit your bid. Please try again.");
    } finally {
      setSubmitting(false);
    }
  };

  if (permissionLoading) {
    return <p className="bid-submit-status" role="status">Loading bid permission status...</p>;
  }

  if (tenderClosed) {
    return <p className="bid-submit-status" role="status">This tender is no longer accepting bids.</p>;
  }

  if (permissionError && !permissionRequest) {
    return (
      <div className="bid-permission-request">
        <p className="bid-submit-status bid-submit-error" role="alert">{permissionError}</p>
        <button type="button" onClick={retryPermissionStatus}>Retry status check</button>
      </div>
    );
  }

  if (!permissionRequest || permissionRequest.status === "REJECTED") {
    return (
      <div className="bid-permission-request">
        {permissionRequest?.status === "REJECTED" ? (
          <p className="bid-submit-status" role="status">Your request to bid was rejected.</p>
        ) : null}
        {permissionError ? <p className="bid-submit-status bid-submit-error" role="alert">{permissionError}</p> : null}
        <button type="button" onClick={handleRequestPermission} disabled={permissionSubmitting}>
          {permissionSubmitting
            ? "Requesting..."
            : permissionRequest?.status === "REJECTED" ? "Request Again" : "Request to Bid"}
        </button>
      </div>
    );
  }

  if (permissionRequest.status === "PENDING") {
    return (
      <div className="bid-permission-request">
        <p className="bid-submit-status" role="status">
          Bid permission request submitted. Waiting for approval.
        </p>
        <button type="button" disabled>Request Pending</button>
      </div>
    );
  }

  return (
    <form className="bid-submit-form" onSubmit={handleSubmit}>
      <p>Your proposal is visible only to the tender organizer and your account.</p>
      <div className="bid-submit-grid">
        <label>Supplier organization<input required maxLength="180" name="supplierOrganization" value={form.supplierOrganization} onChange={update} /></label>
        <label>Contact person<input required maxLength="140" name="contactName" value={form.contactName} onChange={update} /></label>
        <label>Contact email<input required type="email" maxLength="180" name="contactEmail" value={form.contactEmail} onChange={update} /></label>
        <label>Proposed amount (INR)<input min="0" type="number" name="amountValue" value={form.amountValue} onChange={update} /></label>
        <label className="bid-submit-wide">Proposal summary<textarea required maxLength="4000" rows="5" name="proposal" value={form.proposal} onChange={update} placeholder="Describe your approach, experience, and delivery plan." /></label>
        <label className="bid-file-field bid-submit-wide"><FileUp size={18} /><span>Attach PDFs <small>Up to 5 files, 10 MB each</small></span><input type="file" accept="application/pdf,.pdf" multiple onChange={(event) => setFiles(Array.from(event.target.files || []))} /></label>
      </div>
      {files.length ? <p className="bid-file-list">{files.map((file) => file.name).join(" · ")}</p> : null}
      {status ? <p className="bid-submit-status" role="status">{status}</p> : null}
      <button type="submit" disabled={submitting}>{submitting ? "Submitting..." : "Submit bid"}<Send size={16} /></button>
    </form>
  );
}
