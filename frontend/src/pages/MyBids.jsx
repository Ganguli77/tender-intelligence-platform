import { useEffect, useState } from "react";
import { ArrowUpRight, FileDown } from "lucide-react";
import { Link } from "react-router-dom";
import { downloadBidDocument, getMyBids } from "../api/tenders";
import "./TenderPages.css";

function formatDate(value) {
  if (!value) return "Date unavailable";
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? "Date unavailable" : date.toLocaleString("en-IN");
}

function formatAmount(value) {
  return value == null ? "Not specified" : `INR ${Number(value).toLocaleString("en-IN")}`;
}

export default function MyBids() {
  const [bids, setBids] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [downloadError, setDownloadError] = useState("");

  useEffect(() => {
    let active = true;
    getMyBids()
      .then((items) => { if (active) setBids(items); })
      .catch((loadError) => { if (active) setError(loadError.message || "Unable to load your bids."); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, []);

  const handleDownload = async (bid, document) => {
    setDownloadError("");
    try {
      await downloadBidDocument(bid.tenderId, bid.id, document.documentId, document.filename);
    } catch (downloadFailure) {
      setDownloadError(downloadFailure.message || "Unable to download this bid document.");
    }
  };

  return (
    <main className="tender-page">
      <section className="tender-hero">
        <span>Bidder workspace</span>
        <h1>My Bids</h1>
        <p>Review the bids you have submitted through NexTender.</p>
      </section>

      {downloadError ? <p className="phase6-status" role="alert">{downloadError}</p> : null}
      {error ? <p className="phase6-status" role="alert">{error}</p> : null}
      {loading ? <p className="phase6-status" role="status">Loading your bids...</p> : null}
      {!loading && !error && bids.length === 0 ? (
        <section className="empty-state">
          <h2>You haven’t submitted any bids yet.</h2>
          <p>Your submitted bids will appear here.</p>
          <Link to="/tenders">Browse tenders <ArrowUpRight size={16} /></Link>
        </section>
      ) : null}

      {!loading && !error && bids.length > 0 ? (
        <section className="phase6-card-grid" aria-label="Submitted bids">
          {bids.map((bid) => (
            <article className="phase6-tender-card" key={bid.id}>
              <span>Status: {bid.status || "Submitted"}</span>
              <h2>{bid.tenderTitle}</h2>
              <p>{bid.tenderLocation || "Location not specified"}</p>
              <p><strong>Bid amount:</strong> {formatAmount(bid.amountValue)}</p>
              <small>Submitted {formatDate(bid.submittedAt)}</small>
              <p>{bid.documents?.length || 0} {bid.documents?.length === 1 ? "document" : "documents"}</p>
              <div>
                <Link to={`/tenders/${bid.tenderId}`}>Open tender <ArrowUpRight size={16} /></Link>
                {bid.documents?.map((document) => (
                  <button
                    type="button"
                    key={document.documentId}
                    onClick={() => handleDownload(bid, document)}
                  >
                    <FileDown size={16} /> {document.filename}
                  </button>
                ))}
              </div>
            </article>
          ))}
        </section>
      ) : null}
    </main>
  );
}
