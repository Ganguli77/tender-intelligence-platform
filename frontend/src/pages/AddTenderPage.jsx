import { useEffect, useRef, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { ArrowLeft, ExternalLink, FileText, Send, Upload, X } from "lucide-react";
import { createTender, getTender, updateTenderById, uploadTenderDocument } from "../api/tenders";
import "./TenderPublishing.css";

const MAX_TENDER_DOCUMENT_SIZE = 10 * 1024 * 1024;

export default function AddTenderPage() {
  const navigate = useNavigate();
  const { id } = useParams();
  const isEditing = Boolean(id);
  const documentInput = useRef(null);
  const [form, setForm] = useState({
    title: "",
    organization: "",
    category: "",
    location: "",
    amountValue: "",
    deadline: "",
    contact: "",
    description: "",
    eligibilityText: "",
    documentsText: "",
    submissionMode: "EXTERNAL_LINK",
    officialUrl: "",
    status: "PUBLISHED",
    publishedDate: "",
  });
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(isEditing);
  const [selectedDocument, setSelectedDocument] = useState(null);
  const [documentError, setDocumentError] = useState("");
  const [uploadingDocument, setUploadingDocument] = useState(false);

  useEffect(() => {
    if (!isEditing) return;
    let mounted = true;
    getTender(id).then((tender) => {
      if (!mounted) return;
      setForm({
        title: tender.title || "",
        organization: tender.organization || "",
        category: tender.category || "",
        location: tender.location || "",
        amountValue: tender.amountValue ? String(tender.amountValue) : "",
        deadline: tender.deadline && tender.deadline !== "Not specified" ? tender.deadline : "",
        contact: tender.contact && tender.contact !== "Not specified" ? tender.contact : "",
        description: tender.description || "",
        eligibilityText: (tender.eligibility || []).join("\n"),
        documentsText: (tender.documents || []).join("\n"),
        submissionMode: tender.submissionMode || "EXTERNAL_LINK",
        officialUrl: tender.officialUrl || "",
        status: tender.status || "PUBLISHED",
        publishedDate: tender.publishedDate && tender.publishedDate !== "Not specified"
          ? tender.publishedDate
          : "",
      });
      setLoading(false);
    }).catch((loadError) => {
      if (!mounted) return;
      setError(loadError.message || "Unable to load this tender.");
      setLoading(false);
    });
    return () => { mounted = false; };
  }, [id, isEditing]);

  const update = (event) => setForm((current) => ({ ...current, [event.target.name]: event.target.value }));

  const selectDocument = (event) => {
    const file = event.target.files?.[0];
    if (!file) return;

    const isPdf = file.name.toLowerCase().endsWith(".pdf")
      && (!file.type || file.type.toLowerCase() === "application/pdf");
    if (!isPdf) {
      setSelectedDocument(null);
      setDocumentError("Only PDF files are allowed.");
      event.target.value = "";
      return;
    }
    if (file.size > MAX_TENDER_DOCUMENT_SIZE) {
      setSelectedDocument(null);
      setDocumentError("File size must be 10 MB or less.");
      event.target.value = "";
      return;
    }

    setSelectedDocument(file);
    setDocumentError("");
    event.target.value = "";
  };

  const removeDocument = () => {
    setSelectedDocument(null);
    setDocumentError("");
    if (documentInput.current) documentInput.current.value = "";
  };

  const handleSubmit = async (event) => {
    event.preventDefault();
    setSaving(true);
    setError("");
    setDocumentError("");
    try {
      const { eligibilityText, documentsText, ...tenderFields } = form;
      const tenderPayload = {
        ...tenderFields,
        amountValue: form.amountValue ? Number(form.amountValue) : 0,
        publishedDate: isEditing ? form.publishedDate || null : new Date().toISOString().slice(0, 10),
        eligibility: eligibilityText.split("\n").map((item) => item.trim()).filter(Boolean),
        documents: documentsText.split("\n").map((item) => item.trim()).filter(Boolean),
      };
      if (isEditing) {
        await updateTenderById(id, tenderPayload);
        navigate(`/tenders/${id}`, { state: { notice: "Tender updated." } });
      } else {
        const createdTender = await createTender(tenderPayload);
        const tenderNotice = form.status === "DRAFT" ? "Draft created." : "Your tender is now listed.";
        if (selectedDocument) {
          if (!createdTender.id) {
            navigate("/my-tenders", {
              state: { notice: "Tender created, but document upload failed. You can upload it later from Tender Details.", noticeType: "error" },
            });
            return;
          }
          setUploadingDocument(true);
          try {
            await uploadTenderDocument(createdTender.id, selectedDocument);
          } catch {
            navigate("/my-tenders", {
              state: { notice: "Tender created, but document upload failed. You can upload it later from Tender Details.", noticeType: "error" },
            });
            return;
          } finally {
            setUploadingDocument(false);
          }
          navigate("/my-tenders", {
            state: { notice: `${tenderNotice} Tender document uploaded: ${selectedDocument.name}` },
          });
        } else {
          navigate("/my-tenders", { state: { notice: tenderNotice } });
        }
      }
    } catch (submitError) {
      setError(submitError.message || "Unable to publish this tender. Please try again.");
    } finally {
      setSaving(false);
    }
  };

  return (
    <main className="tender-publishing-page">
      <button className="publishing-back" type="button" onClick={() => navigate(-1)}><ArrowLeft size={17} /> Back</button>
      <header className="publishing-heading">
        <span>ORGANIZER WORKSPACE</span>
        <h1>{isEditing ? "Edit tender" : "Publish a tender"}</h1>
        <p>{isEditing ? "Update tender information. Use the tender actions to change its status." : "Share the opportunity, eligibility criteria, and how suppliers should respond."}</p>
      </header>

      {loading ? <p className="publishing-error" role="status">Loading tender...</p> : null}
      <form className="publishing-form" onSubmit={handleSubmit}>
        <section className="publishing-section">
          <div className="publishing-section-heading"><span>01</span><div><h2>Tender details</h2><p>Give suppliers the information they need to decide whether to respond.</p></div></div>
          <div className="publishing-grid">
            <label className="publishing-field publishing-field--wide">Tender title<input required maxLength="180" name="title" value={form.title} onChange={update} placeholder="e.g. Regional equipment supply contract" /></label>
            <label className="publishing-field">Organization<input required maxLength="140" name="organization" value={form.organization} onChange={update} placeholder="Issuing organization" /></label>
            <label className="publishing-field">Category<input required name="category" value={form.category} onChange={update} placeholder="Construction, IT, healthcare..." /></label>
            <label className="publishing-field">Location<input required name="location" value={form.location} onChange={update} placeholder="City, state or nationwide" /></label>
            <label className="publishing-field">Estimated value (INR)<input min="0" type="number" name="amountValue" value={form.amountValue} onChange={update} placeholder="Optional" /></label>
            <label className="publishing-field">Submission deadline<input required type="date" min={isEditing ? undefined : new Date().toISOString().slice(0, 10)} name="deadline" value={form.deadline} onChange={update} /></label>
            <label className="publishing-field">Contact email or phone<input name="contact" value={form.contact} onChange={update} placeholder="Procurement contact" /></label>
            <label className="publishing-field publishing-field--wide">Description<textarea required maxLength="4000" rows="4" name="description" value={form.description} onChange={update} placeholder="Scope, delivery expectations, and key dates" /></label>
            <label className="publishing-field">Eligibility criteria<textarea rows="4" name="eligibilityText" value={form.eligibilityText} onChange={update} placeholder="One requirement per line" /></label>
            <label className="publishing-field">Required documents<textarea rows="4" name="documentsText" value={form.documentsText} onChange={update} placeholder="One document per line" /></label>
            <label className="publishing-field publishing-field--wide">Tender status
              <select name="status" value={form.status} onChange={update} disabled={isEditing}>
                <option value="DRAFT">Draft</option>
                <option value="PUBLISHED">Published</option>
                <option value="CLOSED">Closed</option>
              </select>
            </label>
          </div>
        </section>

        {!isEditing ? (
          <section className="publishing-section">
            <div className="publishing-section-heading"><span>02</span><div><h2>Tender Document</h2><p>Attach the official tender PDF for suppliers to review.</p></div></div>
            <div className="publishing-document">
              <label className="publishing-document-picker">
                <Upload size={17} />
                {selectedDocument ? "Replace PDF" : "Upload Tender PDF"}
                <input
                  ref={documentInput}
                  type="file"
                  accept="application/pdf,.pdf"
                  onChange={selectDocument}
                  disabled={saving}
                />
              </label>
              <span className="publishing-document-hint">PDF only · Maximum 10 MB</span>
              {selectedDocument ? (
                <div className="publishing-document-selected">
                  <FileText size={19} />
                  <div><strong>{selectedDocument.name}</strong><span>10 MB maximum</span></div>
                  <button type="button" onClick={removeDocument} disabled={saving} aria-label="Remove selected tender PDF"><X size={17} /></button>
                </div>
              ) : null}
              {uploadingDocument ? <p className="publishing-document-status" role="status">Uploading tender document...</p> : null}
              {documentError ? <p className="publishing-error" role="alert">{documentError}</p> : null}
            </div>
          </section>
        ) : null}

        <section className="publishing-section">
          <div className="publishing-section-heading"><span>{isEditing ? "02" : "03"}</span><div><h2>How should suppliers submit?</h2><p>Choose the response route for this tender.</p></div></div>
          <div className="submission-choice-grid">
            <label className={`submission-choice ${form.submissionMode === "EXTERNAL_LINK" ? "is-selected" : ""}`}>
              <input type="radio" name="submissionMode" value="EXTERNAL_LINK" checked={form.submissionMode === "EXTERNAL_LINK"} onChange={update} />
              <ExternalLink size={19} /><strong>Official portal</strong><span>Send suppliers to your procurement website.</span>
            </label>
            <label className={`submission-choice ${form.submissionMode === "PLATFORM" ? "is-selected" : ""}`}>
              <input type="radio" name="submissionMode" value="PLATFORM" checked={form.submissionMode === "PLATFORM"} onChange={update} />
              <Send size={19} /><strong>Submit on NexTender</strong><span>Receive proposals and PDF documents in your inbox.</span>
            </label>
          </div>
          {form.submissionMode === "EXTERNAL_LINK" ? (
            <label className="publishing-field publishing-field--wide official-link-field">Official tender or submission URL<input required type="url" name="officialUrl" value={form.officialUrl} onChange={update} placeholder="https://procurement.organization.gov/tender/123" /></label>
          ) : null}
        </section>

        {error ? <p className="publishing-error" role="alert">{error}</p> : null}
        <footer className="publishing-actions"><span>{form.status === "DRAFT" ? "Draft listings are private." : "Published listings appear in tender search."}</span><button type="submit" disabled={saving}>{saving ? "Saving..." : isEditing ? "Save tender" : form.status === "DRAFT" ? "Save draft" : "Publish tender"}<Send size={16} /></button></footer>
      </form>
    </main>
  );
}
