// Central API base so every screen talks to the same backend host.
const API_BASE_URL =
  import.meta.env.VITE_API_BASE_URL || "/api";

function getAuthHeaders() {
  if (typeof window === "undefined") {
    return {};
  }

  const auth = window.localStorage.getItem("tenderAuth");
  if (!auth) {
    return {};
  }

  try {
    const parsed = JSON.parse(auth);
    return parsed.token ? { Authorization: `Bearer ${parsed.token}` } : {};
  } catch {
    return {};
  }
}

const TENDERS_URL = `${API_BASE_URL}/tenders`;
const INSIGHTS_URL = `${TENDERS_URL}/insights`;
const AI_INSIGHTS_URL = `${TENDERS_URL}/ai-insights`;
const RECOMMENDATIONS_URL = `${TENDERS_URL}/recommendations`;
const AI_URL = `${API_BASE_URL}/ai`;
const SAVED_TENDERS_URL = `${API_BASE_URL}/saved-tenders`;
const ALERTS_URL = `${API_BASE_URL}/alerts`;


// Normalize backend responses into a single frontend shape.
export function normalizeTender(tender = {}) {
  return {
    id: tender.id ?? tender._id,
    title: tender.title || tender.name || "Untitled Tender",
    organization: tender.organization || tender.org || "Not specified",
    buyerType: tender.buyerType || "Government",
    category: tender.category || "General",
    location: tender.location || "Not specified",
    status: tender.status || "Open",
    referenceNo: tender.referenceNo || `TND-${tender.id ?? tender._id}`,
    publishedDate: tender.publishedDate || "Not specified",
    deadline: tender.deadline || "Not specified",
    amountValue: tender.amountValue || tender.value || 0,
    amount: tender.amount || "Not specified",
    bidSecurity: tender.bidSecurity || "Not specified",
    emd: tender.emd || tender.bidSecurity || "Not specified",
    tenderFee: tender.tenderFee || "Not specified",
    contact: tender.contact || "Not specified",
    contactName: tender.contactName || "Procurement Officer",
    contactEmail: tender.contactEmail || (String(tender.contact || "").includes("@") ? tender.contact : ""),
    contactPhone: tender.contactPhone || "",
    website: tender.website || "",
    bidOpeningDate: tender.bidOpeningDate || "",
    eligibility: tender.eligibility || [],
    documents: tender.documents || [],
    description: tender.description || "No description available.",
    aiScore: tender.aiScore ?? tender.matchScore ?? null,
    riskLevel: tender.riskLevel ?? tender.risk ?? null,
    submissionMode: tender.submissionMode || (tender.officialUrl ? "EXTERNAL_LINK" : "INFO_ONLY"),
    officialUrl: tender.officialUrl || "",
  };
}

export function normalizeTenderRecommendation(recommendation = {}) {
  return {
    tender: normalizeTender(recommendation.tender || recommendation),
    matchPercentage:
      recommendation.matchPercentage ??
      recommendation.score ??
      recommendation.aiScore ??
      0,
    reasonBadge:
      recommendation.reasonBadge ||
      recommendation.badge ||
      "Recommended",
    confidenceLabel:
      recommendation.confidenceLabel ||
      "Relevant",
    aiExplanation:
      recommendation.aiExplanation ||
      "Recommended based on current tender intelligence signals.",
    scoreBreakdown: Array.isArray(recommendation.scoreBreakdown)
      ? recommendation.scoreBreakdown
      : [],
    reasons: Array.isArray(recommendation.reasons)
      ? recommendation.reasons
      : [],
  };
}



// Convert failed HTTP responses into readable errors.
async function parseResponse(response) {
  if (!response.ok) {
    const text = await response.text();
    let message = text || response.statusText;
    try {
      const body = JSON.parse(text);
      message = body.message || body.error || message;
    } catch {
      // Keep non-JSON response text as the error message.
    }
    throw new Error(message || `API Error ${response.status}`);
  }

  return response.json();
}

function buildUrl(baseUrl, params = {}) {
  const url = new URL(baseUrl, typeof window === "undefined" ? "http://localhost" : window.location.origin);

  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== "" && value !== "ALL") {
      url.searchParams.set(key, value);
    }
  });

  return url.toString();
}

// Keep fallback handling in one place so dashboard/list/details all resolve the same way.
export function resolveTenderCollection(primary = [], fallback = []) {
  const normalizedPrimary = Array.isArray(primary) ? primary.map(normalizeTender) : [];
  const normalizedFallback = Array.isArray(fallback) ? fallback.map(normalizeTender) : [];

  if (!normalizedPrimary.length) {
    return normalizedFallback;
  }

  const merged = [];
  const seenKeys = new Set();

  const getTenderKey = (tender) => tender?.id ?? tender?.referenceNo ?? tender?.title;

  [...normalizedPrimary, ...normalizedFallback].forEach((tender) => {
    const key = getTenderKey(tender);
    if (!key || seenKeys.has(key)) {
      return;
    }

    seenKeys.add(key);
    merged.push(tender);
  });

  return merged;
}

export async function getTenders(params = {}, options = {}) {
  try {
    const response = await fetch(buildUrl(TENDERS_URL, params), {
      headers: getAuthHeaders(),
      signal: options.signal,
    });
    const data = await parseResponse(response);
    if (Array.isArray(data)) return data.map(normalizeTender);
    if (Array.isArray(data?.content)) return data.content.map(normalizeTender);
    return [];
  } catch (error) {
    console.error("getTenders failed:", error);
    throw error;
  }
}

export async function searchTenders(searchParams = {}) {
  return getTenders(searchParams);
}

export async function getTender(id) {
  try {
    const response = await fetch(`${TENDERS_URL}/${id}`, {
      headers: getAuthHeaders(),
    });
    const data = await parseResponse(response);
    return normalizeTender(data);
  } catch (error) {
    console.error("getTender failed:", error);
    throw error;
  }
}

export async function getTenderAiSummary(id) {
  const response = await fetch(`${TENDERS_URL}/${id}/ai-summary`, {
    headers: getAuthHeaders(),
  });
  return parseResponse(response);
}

export async function getTenderAiAnalysis(id) {
  const response = await fetch(`${AI_URL}/${id}`, {
    headers: getAuthHeaders(),
  });
  return parseResponse(response);
}

export async function analyzeTenderWithAi(id) {
  const response = await fetch(`${AI_URL}/analyze/${id}`, {
    method: "POST",
    headers: getAuthHeaders(),
  });
  return parseResponse(response);
}

export async function getTenderChatHistory(id) {
  const response = await fetch(`${AI_URL}/chat/${id}/history`, {
    headers: getAuthHeaders(),
  });
  const data = await parseResponse(response);
  return Array.isArray(data) ? data : [];
}

export async function sendTenderChatMessage(id, message) {
  const response = await fetch(`${AI_URL}/chat/${id}`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...getAuthHeaders() },
    body: JSON.stringify({ message }),
  });
  return parseResponse(response);
}

export async function clearTenderChatHistory(id) {
  const response = await fetch(`${AI_URL}/chat/${id}/history`, {
    method: "DELETE",
    headers: getAuthHeaders(),
  });

  if (!response.ok) {
    const text = await response.text();
    throw new Error(`API Error ${response.status}: ${text || response.statusText}`);
  }
}

export async function createTender(tender) {
  const response = await fetch(TENDERS_URL, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...getAuthHeaders() },
    body: JSON.stringify(tender),
  });

  const data = await parseResponse(response);
  return normalizeTender(data);
}

export async function getMyTenders() {
  const response = await fetch(`${TENDERS_URL}/mine`, { headers: getAuthHeaders() });
  const data = await parseResponse(response);
  return Array.isArray(data) ? data.map(normalizeTender) : [];
}

export async function getMyBids() {
  const response = await fetch(`${API_BASE_URL}/bids/my`, { headers: getAuthHeaders() });
  const data = await parseResponse(response);
  return Array.isArray(data) ? data : [];
}

export async function submitTenderBid(tenderId, submission, files = []) {
  const formData = new FormData();
  formData.append("submission", new Blob([JSON.stringify(submission)], { type: "application/json" }));
  files.forEach((file) => formData.append("files", file));

  const response = await fetch(`${TENDERS_URL}/${tenderId}/submissions`, {
    method: "POST",
    headers: getAuthHeaders(),
    body: formData,
  });
  return parseResponse(response);
}

export async function getTenderSubmissions(tenderId) {
  const response = await fetch(`${TENDERS_URL}/${tenderId}/submissions`, { headers: getAuthHeaders() });
  const data = await parseResponse(response);
  return Array.isArray(data) ? data : [];
}

export async function updateBidSubmissionStatus(tenderId, submissionId, status) {
  const response = await fetch(`${TENDERS_URL}/${tenderId}/submissions/${submissionId}/status`, {
    method: "PUT",
    headers: { ...getAuthHeaders(), "Content-Type": "application/json" },
    body: JSON.stringify({ status }),
  });
  return parseResponse(response);
}

export async function getBidPermissionRequest(tenderId) {
  const response = await fetch(`${TENDERS_URL}/${tenderId}/bid-permission`, {
    headers: getAuthHeaders(),
  });
  if (response.status === 204) return null;
  return parseResponse(response);
}

export async function createBidPermissionRequest(tenderId) {
  const response = await fetch(`${TENDERS_URL}/${tenderId}/bid-permission-requests`, {
    method: "POST",
    headers: getAuthHeaders(),
  });
  return parseResponse(response);
}

export async function getBidPermissionRequests(tenderId) {
  const response = await fetch(`${TENDERS_URL}/${tenderId}/bid-permission-requests`, {
    headers: getAuthHeaders(),
  });
  const data = await parseResponse(response);
  return Array.isArray(data) ? data : [];
}

export async function reviewBidPermissionRequest(tenderId, requestId, decision) {
  if (!["approve", "reject"].includes(decision)) {
    throw new Error("Unsupported bid permission decision.");
  }
  const response = await fetch(
    `${TENDERS_URL}/${tenderId}/bid-permission-requests/${requestId}/${decision}`,
    {
      method: "PUT",
      headers: getAuthHeaders(),
    },
  );
  return parseResponse(response);
}

export async function downloadBidDocument(tenderId, submissionId, documentId, fileName) {
  const response = await fetch(`${TENDERS_URL}/${tenderId}/submissions/${submissionId}/documents/${documentId}`, {
    headers: getAuthHeaders(),
  });
  if (!response.ok) throw new Error(`Unable to download ${fileName}.`);
  const url = URL.createObjectURL(await response.blob());
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = fileName;
  anchor.click();
  URL.revokeObjectURL(url);
}

export async function getNotifications() {
  const response = await fetch(`${API_BASE_URL}/notifications`, { headers: getAuthHeaders() });
  const data = await parseResponse(response);
  return Array.isArray(data) ? data : [];
}

export async function markNotificationRead(id) {
  const response = await fetch(`${API_BASE_URL}/notifications/${id}/read`, {
    method: "PUT",
    headers: getAuthHeaders(),
  });
  return parseResponse(response);
}

export async function getTenderInsights() {
  const response = await fetch(INSIGHTS_URL, {
    headers: getAuthHeaders(),
  });
  const data = await parseResponse(response);

  return {
    ...data,
    closingSoon: (data.closingSoon || []).map(normalizeTender),
    byCategory: data.byCategory || {},
    byStatus: data.byStatus || {},
  };
}

export async function getTenderAiInsights() {
  const response = await fetch(AI_INSIGHTS_URL, {
    headers: getAuthHeaders(),
  });
  const data = await parseResponse(response);

  return {
    ...data,
    closingSoon: data.closingSoon || data.closingSoonSummaries || [],
    closingSoonSummaries: data.closingSoonSummaries || data.closingSoon || [],
    topOpportunities: data.topOpportunities || [],
    recommendedActions: data.recommendedActions || [],
    byCategory: data.byCategory || {},
    byStatus: data.byStatus || {},
  };
}

export async function getAiDashboardInsights() {
  const response = await fetch(`${AI_URL}/dashboard`, {
    headers: getAuthHeaders(),
  });
  return parseResponse(response);
}

export async function getTenderRecommendations(options = {}) {
  const recentTenderIds = Array.isArray(options)
    ? options
    : options.recentTenderIds || options.viewedTenderIds || [];
  const ids = Array.isArray(recentTenderIds)
    ? recentTenderIds.filter((id) => id !== undefined && id !== null && id !== "")
    : [];

  const response = await fetch(buildUrl(RECOMMENDATIONS_URL, {
    viewedTenderIds: ids.join(","),
    keywords: Array.isArray(options) ? undefined : options.keywords,
    limit: Array.isArray(options) ? undefined : options.limit,
  }), {
    headers: getAuthHeaders(),
  });
  const data = await parseResponse(response);

  return Array.isArray(data) ? data.map(normalizeTenderRecommendation) : [];
}



export async function updateTenderById(id, tender) {
  const response = await fetch(`${TENDERS_URL}/${id}`, {
    method: "PUT",
    headers: { "Content-Type": "application/json", ...getAuthHeaders() },
    body: JSON.stringify(tender),
  });

  const data = await parseResponse(response);
  return normalizeTender(data);
}

export async function deleteTenderById(id) {
  const response = await fetch(`${TENDERS_URL}/${id}`, {
    method: "DELETE",
    headers: getAuthHeaders(),
  });

  if (!response.ok) {
    const text = await response.text();
    throw new Error(`API Error ${response.status}: ${text || response.statusText}`);
  }
}

export async function getTenderDocuments(tenderId) {
  const response = await fetch(`${TENDERS_URL}/${tenderId}/documents`, {
    headers: getAuthHeaders(),
  });
  const data = await parseResponse(response);
  return Array.isArray(data) ? data : [];
}

export async function uploadTenderDocument(tenderId, file) {
  const formData = new FormData();
  formData.append("file", file);
  const response = await fetch(`${TENDERS_URL}/${tenderId}/documents`, {
    method: "POST",
    headers: getAuthHeaders(),
    body: formData,
  });
  return parseResponse(response);
}

export async function deleteTenderDocument(tenderId, documentId) {
  const response = await fetch(`${TENDERS_URL}/${tenderId}/documents/${documentId}`, {
    method: "DELETE",
    headers: getAuthHeaders(),
  });
  if (!response.ok) {
    const text = await response.text();
    throw new Error(`API Error ${response.status}: ${text || response.statusText}`);
  }
}

export async function downloadTenderDocument(tenderId, documentId, fileName, preview = false) {
  const action = preview ? "preview" : "download";
  const response = await fetch(`${TENDERS_URL}/${tenderId}/documents/${documentId}/${action}`, {
    headers: getAuthHeaders(),
  });
  if (!response.ok) throw new Error(`Unable to open ${fileName}.`);
  const url = URL.createObjectURL(await response.blob());
  if (preview) {
    window.open(url, "_blank", "noopener,noreferrer");
  } else {
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = fileName;
    anchor.click();
  }
  window.setTimeout(() => URL.revokeObjectURL(url), preview ? 60_000 : 1000);
}

export async function publishTenderById(id) {
  const response = await fetch(`${TENDERS_URL}/${id}/publish`, {
    method: "POST",
    headers: getAuthHeaders(),
  });
  return parseResponse(response);
}

export async function closeTenderById(id) {
  const response = await fetch(`${TENDERS_URL}/${id}/close`, {
    method: "POST",
    headers: getAuthHeaders(),
  });
  return parseResponse(response);
}

export async function getSavedTenders(options = {}) {
  const { page = 0, size = 50 } = options;
  const response = await fetch(buildUrl(SAVED_TENDERS_URL, { page, size }), {
    headers: getAuthHeaders(),
  });
  const data = await parseResponse(response);
  const savedItems = Array.isArray(data) ? data : data?.content;
  return Array.isArray(savedItems)
    ? savedItems.map((item) => ({ ...item, tender: normalizeTender(item.tender || {}) }))
    : [];
}

export async function saveTender(id) {
  const response = await fetch(`${SAVED_TENDERS_URL}/${id}`, {
    method: "POST",
    headers: getAuthHeaders(),
  });
  const data = await parseResponse(response);
  return data;
}

export async function removeSavedTender(id) {
  const response = await fetch(`${SAVED_TENDERS_URL}/${id}`, {
    method: "DELETE",
    headers: getAuthHeaders(),
  });

  if (!response.ok) {
    const text = await response.text();
    throw new Error(`API Error ${response.status}: ${text || response.statusText}`);
  }
}

export async function isTenderSaved(id) {
  const response = await fetch(`${SAVED_TENDERS_URL}/${id}/status`, {
    headers: getAuthHeaders(),
  });
  const data = await parseResponse(response);
  return Boolean(data.saved);
}

export async function getSavedTenderCount() {
  const response = await fetch(`${SAVED_TENDERS_URL}/count`, {
    headers: getAuthHeaders(),
  });
  const data = await parseResponse(response);
  return Number(data.count || 0);
}

export async function getAlerts() {
  const response = await fetch(ALERTS_URL, {
    headers: getAuthHeaders(),
  });
  const data = await parseResponse(response);
  return Array.isArray(data) ? data : [];
}

export async function createAlert(alert) {
  const response = await fetch(ALERTS_URL, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...getAuthHeaders() },
    body: JSON.stringify(alert),
  });
  return parseResponse(response);
}

export async function deleteAlert(id) {
  const response = await fetch(`${ALERTS_URL}/${id}`, {
    method: "DELETE",
    headers: getAuthHeaders(),
  });

  if (!response.ok) {
    const text = await response.text();
    throw new Error(`API Error ${response.status}: ${text || response.statusText}`);
  }
}
