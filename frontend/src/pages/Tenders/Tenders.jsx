import { useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import {
  AlertCircle,
  ArrowUpRight,
  Bookmark,
  BookmarkCheck,
  Building2,
  CalendarDays,
  Clock3,
  Filter,
  IndianRupee,
  Leaf,
  MapPin,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  Sparkles,
  X,
} from "lucide-react";

import { getSavedTenders as getBackendSavedTenders, getTenders, removeSavedTender, saveTender } from "../../api/tenders";
import TenderPagination from "../../components/tenders/TenderPagination";
import {
  getSavedTenderIds,
  removeSavedTender as removeLocalSavedTender,
  saveTender as saveLocalTender,
  SAVED_TENDERS_EVENT,
  toggleSavedTender,
} from "../../utils/savedTenders";
import "./Tenders.css";

const initialFilters = {
  location: "",
  state: "",
  category: "",
  organization: "",
  status: "",
  minValue: "",
  maxValue: "",
  publishedDate: "",
  deadlineDate: "",
  minAiScore: "",
  maxAiScore: "",
};

function normalizeForMarketplace(tender, index) {
  const source = tender || {};
  const location = source.location || "Not specified";
  const state = source.state || location.split(",").map((part) => part.trim()).filter(Boolean).at(-1) || "Not specified";
  const amountCandidate = source.amountValue ?? source.value;
  const amount = Number(amountCandidate);
  const rawScore = source.aiScore ?? source.matchScore ?? null;
  const score = rawScore === null || rawScore === "" ? null : Number(String(rawScore).replace("%", "").trim());
  const deadline = source.deadline === "Not specified" ? "" : source.deadline || source.deadlineDate || "";
  const publishedDate = source.publishedDate === "Not specified" ? "" : source.publishedDate || source.createdAt || "";

  return {
    ...source,
    id: source.id ?? source._id ?? "",
    title: source.title || source.name || "Title not provided",
    organization: source.organization || source.org || "Not specified",
    category: source.category || "Not specified",
    location,
    state,
    status: source.status || "Not specified",
    amountValue: Number.isFinite(amount) && amount > 0 ? amount : null,
    amount: source.amount || "",
    publishedDate,
    deadline,
    aiScore: Number.isFinite(score) && score >= 0 && score <= 100 ? score : null,
    riskLevel: source.riskLevel || source.risk || null,
    description: source.description || "",
    key: source.id ?? source._id ?? source.referenceNo ?? source.title ?? `tender-${index}`,
  };
}

function uniqueSorted(values) {
  return Array.from(new Set(values.filter((value) => value && value !== "Not specified"))).sort((a, b) =>
    a.localeCompare(b)
  );
}

function parseDate(value) {
  const date = value ? new Date(value) : null;
  return date && !Number.isNaN(date.getTime()) ? date.getTime() : 0;
}

function matchesText(tender, query) {
  if (!query.trim()) return true;

  const haystack = [
    tender.title,
    tender.organization,
    tender.category,
    tender.location,
    tender.description,
    tender.referenceNo,
  ]
    .join(" ")
    .toLowerCase();

  return haystack.includes(query.trim().toLowerCase());
}

function isAfterOrSame(value, selectedDate) {
  return !selectedDate || (parseDate(value) > 0 && parseDate(value) >= parseDate(selectedDate));
}

function isBeforeOrSame(value, selectedDate) {
  return !selectedDate || (parseDate(value) > 0 && parseDate(value) <= parseDate(selectedDate));
}

function daysUntil(value) {
  const deadline = value ? new Date(value) : null;
  if (!deadline || Number.isNaN(deadline.getTime())) return null;
  return Math.ceil((deadline.setHours(0, 0, 0, 0) - new Date().setHours(0, 0, 0, 0)) / 86400000);
}

function getMarketplaceStatus(tender) {
  const days = daysUntil(tender.deadline);
  if (days !== null && days < 0) return "Closed";
  if (days !== null && days <= 30) return "Closing Soon";
  return tender.status || "Status not listed";
}

function formatValue(tender) {
  const amount = Number(tender.amountValue);
  if (Number.isFinite(amount) && amount >= 10000000) return `₹${(amount / 10000000).toFixed(2)} Cr`;
  if (Number.isFinite(amount) && amount >= 100000) return `₹${(amount / 100000).toFixed(2)} L`;
  if (Number.isFinite(amount) && amount > 0) return `₹${new Intl.NumberFormat("en-IN").format(amount)}`;
  if (tender.amount && tender.amount !== "Not specified") return tender.amount;
  return "Value undisclosed";
}

function formatDate(value) {
  const date = value ? new Date(value) : null;
  if (!date || Number.isNaN(date.getTime())) return "Date not listed";
  return new Intl.DateTimeFormat("en-IN", { day: "2-digit", month: "short", year: "numeric" }).format(date);
}

function sortTenders(tenders, sortBy) {
  const sorted = [...tenders];
  if (sortBy === "highestValue") {
    return sorted.sort((a, b) => (b.amountValue ?? -1) - (a.amountValue ?? -1));
  }
  if (sortBy === "highestMatch") {
    return sorted.sort((a, b) => (b.aiScore ?? -1) - (a.aiScore ?? -1));
  }
  if (sortBy === "recentlyAdded") {
    return sorted.sort((a, b) => parseDate(b.publishedDate) - parseDate(a.publishedDate));
  }

  return sorted.sort((a, b) => {
    const aDays = daysUntil(a.deadline);
    const bDays = daysUntil(b.deadline);
    return (aDays === null || aDays < 0 ? Number.MAX_SAFE_INTEGER : aDays)
      - (bDays === null || bDays < 0 ? Number.MAX_SAFE_INTEGER : bDays);
  });
}

function FilterPanel({ filters, options, hasAiScores, onFilterChange, onReset, onClose }) {
  return (
    <aside className="marketplace-filter-panel" aria-label="Tender filters">
      <div className="marketplace-filter-panel__header">
        <div>
          <span>Refine your search</span>
          <h2 id="marketplace-filter-title">Filters</h2>
        </div>
        <button className="marketplace-icon-button" type="button" onClick={onClose} aria-label="Close filters">
          <X size={18} />
        </button>
      </div>

      <div className="marketplace-filter-panel__fields">
        <label className="marketplace-field">
          <span>Location</span>
          <select value={filters.location} onChange={(event) => onFilterChange("location", event.target.value)}>
            <option value="">All locations</option>
            {options.locations.map((location) => <option value={location} key={location}>{location}</option>)}
          </select>
        </label>
        <label className="marketplace-field">
          <span>State</span>
          <select value={filters.state} onChange={(event) => onFilterChange("state", event.target.value)}>
            <option value="">All states</option>
            {options.states.map((state) => <option value={state} key={state}>{state}</option>)}
          </select>
        </label>
        <label className="marketplace-field">
          <span>Category</span>
          <select value={filters.category} onChange={(event) => onFilterChange("category", event.target.value)}>
            <option value="">All categories</option>
            {options.categories.map((category) => <option value={category} key={category}>{category}</option>)}
          </select>
        </label>
        <label className="marketplace-field">
          <span>Organization</span>
          <select value={filters.organization} onChange={(event) => onFilterChange("organization", event.target.value)}>
            <option value="">All organizations</option>
            {options.organizations.map((organization) => <option value={organization} key={organization}>{organization}</option>)}
          </select>
        </label>
        <label className="marketplace-field">
          <span>Status</span>
          <select value={filters.status} onChange={(event) => onFilterChange("status", event.target.value)}>
            <option value="">All statuses</option>
            {options.statuses.map((status) => <option value={status} key={status}>{status}</option>)}
          </select>
        </label>

        <div className="marketplace-filter-panel__group">
          <span>Value range (INR)</span>
          <div className="marketplace-filter-panel__range">
            <label className="marketplace-field">
              <span className="marketplace-sr-only">Minimum value in INR</span>
              <input
                type="number"
                min="0"
                placeholder="Minimum"
                value={filters.minValue}
                onChange={(event) => onFilterChange("minValue", event.target.value)}
              />
            </label>
            <label className="marketplace-field">
              <span className="marketplace-sr-only">Maximum value in INR</span>
              <input
                type="number"
                min="0"
                placeholder="Maximum"
                value={filters.maxValue}
                onChange={(event) => onFilterChange("maxValue", event.target.value)}
              />
            </label>
          </div>
        </div>

        <div className="marketplace-filter-panel__range">
          <label className="marketplace-field">
            <span>Published after</span>
            <input type="date" value={filters.publishedDate} onChange={(event) => onFilterChange("publishedDate", event.target.value)} />
          </label>
          <label className="marketplace-field">
            <span>Deadline before</span>
            <input type="date" value={filters.deadlineDate} onChange={(event) => onFilterChange("deadlineDate", event.target.value)} />
          </label>
        </div>

        {hasAiScores && (
          <div className="marketplace-filter-panel__group">
            <span>AI match score</span>
            <div className="marketplace-filter-panel__range">
              <label className="marketplace-field">
                <span className="marketplace-sr-only">Minimum AI match score</span>
                <input
                  type="number"
                  min="0"
                  max="100"
                  placeholder="Minimum"
                  value={filters.minAiScore}
                  onChange={(event) => onFilterChange("minAiScore", event.target.value)}
                />
              </label>
              <label className="marketplace-field">
                <span className="marketplace-sr-only">Maximum AI match score</span>
                <input
                  type="number"
                  min="0"
                  max="100"
                  placeholder="Maximum"
                  value={filters.maxAiScore}
                  onChange={(event) => onFilterChange("maxAiScore", event.target.value)}
                />
              </label>
            </div>
          </div>
        )}
      </div>

      <div className="marketplace-filter-panel__footer">
        <button className="marketplace-button marketplace-button--secondary" type="button" onClick={onReset}>
          <RotateCcw size={16} /> Clear all
        </button>
        <button className="marketplace-button marketplace-button--primary" type="button" onClick={onClose}>
          Show results
        </button>
      </div>
    </aside>
  );
}

function TenderCard({ tender, saved, onToggleSaved }) {
  const status = getMarketplaceStatus(tender);
  const days = daysUntil(tender.deadline);
  const isUrgent = days !== null && days >= 0 && days <= 7;
  const detailPath = tender.id ? `/tenders/${tender.id}` : null;

  return (
    <article className="marketplace-tender-card">
      <div className="marketplace-tender-card__topline">
        <span className={`marketplace-status marketplace-status--${status.toLowerCase().replace(/[^a-z0-9]+/g, "-")}`}>
          <i aria-hidden="true" />
          {status}
        </span>
        <button
          className={`marketplace-save-button${saved ? " is-saved" : ""}`}
          type="button"
          aria-label={saved ? `Remove ${tender.title} from saved tenders` : `Save ${tender.title}`}
          aria-pressed={saved}
          onClick={() => onToggleSaved(tender.id)}
          disabled={!tender.id}
        >
          {saved ? <BookmarkCheck size={18} /> : <Bookmark size={18} />}
          <span>{saved ? "Saved" : "Save"}</span>
        </button>
      </div>

      <div className="marketplace-tender-card__title-block">
        <div className="marketplace-tender-card__eyebrow">
          {tender.category !== "Not specified" && <span>{tender.category}</span>}
          {tender.referenceNo && <span>{tender.referenceNo}</span>}
        </div>
        <h3>
          {detailPath ? <Link to={detailPath}>{tender.title}</Link> : tender.title}
        </h3>
        <p className="marketplace-tender-card__organization">
          <Building2 size={16} />
          {tender.organization}
        </p>
      </div>

      <dl className="marketplace-tender-card__facts">
        <div>
          <dt><IndianRupee size={15} /> Estimated value</dt>
          <dd>{formatValue(tender)}</dd>
        </div>
        <div>
          <dt><MapPin size={15} /> Location</dt>
          <dd>{tender.location}</dd>
        </div>
        <div>
          <dt><CalendarDays size={15} /> Submission deadline</dt>
          <dd className={isUrgent ? "is-urgent" : ""}>
            {tender.deadline ? formatDate(tender.deadline) : "Not listed"}
            {isUrgent && <small>{days === 0 ? "Due today" : `${days} days left`}</small>}
          </dd>
        </div>
      </dl>

      <div className="marketplace-tender-card__assessments">
        <div className="marketplace-assessment">
          <span className="marketplace-assessment__icon marketplace-assessment__icon--ai"><Sparkles size={16} /></span>
          <span className="marketplace-assessment__label">AI match</span>
          <strong>{tender.aiScore === null ? "Not analyzed" : `${Math.round(tender.aiScore)}%`}</strong>
        </div>
        <div className="marketplace-assessment">
          <span className="marketplace-assessment__icon marketplace-assessment__icon--risk"><ShieldCheck size={16} /></span>
          <span className="marketplace-assessment__label">Risk review</span>
          <strong>{tender.riskLevel || "Not assessed"}</strong>
        </div>
      </div>

      <div className="marketplace-tender-card__actions">
        {detailPath ? (
          <>
            <Link className="marketplace-button marketplace-button--secondary" to={detailPath}>
              View tender <ArrowUpRight size={16} />
            </Link>
            <Link className="marketplace-button marketplace-button--primary" to={detailPath}>
              Analyze with AI <Sparkles size={16} />
            </Link>
          </>
        ) : (
          <span className="marketplace-tender-card__unavailable">Tender details unavailable</span>
        )}
      </div>
    </article>
  );
}

export default function Tenders() {
  const [allTenders, setAllTenders] = useState([]);
  const [searchQuery, setSearchQuery] = useState("");
  const [filters, setFilters] = useState(initialFilters);
  const [savedTenderIds, setSavedTenderIds] = useState(getSavedTenderIds);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState("");
  const [saveStatus, setSaveStatus] = useState("");
  const [isFilterOpen, setIsFilterOpen] = useState(false);
  const [valueBand, setValueBand] = useState("");
  const [quickFilters, setQuickFilters] = useState([]);
  const [sortBy, setSortBy] = useState("closingSoon");
  const [refreshing, setRefreshing] = useState(false);
  const [refreshKey, setRefreshKey] = useState(0);
  const [currentPage, setCurrentPage] = useState(1);
  const [pageSize, setPageSize] = useState(10);

  useEffect(() => {
    let isMounted = true;

    async function loadTenders() {
      setIsLoading(true);
      setError("");

      try {
        const apiTenders = await getTenders();
        if (isMounted) setAllTenders(apiTenders.map(normalizeForMarketplace));
      } catch (loadError) {
        if (isMounted) {
          setAllTenders([]);
          setError("The live tender list could not be loaded. Please try again.");
          console.error("Tender marketplace load failed:", loadError);
        }
      } finally {
        if (isMounted) {
          setIsLoading(false);
          setRefreshing(false);
        }
      }
    }

    loadTenders();
    return () => {
      isMounted = false;
    };
  }, [refreshKey]);

  useEffect(() => {
    let isMounted = true;

    async function loadSavedTenderIds() {
      try {
        const saved = await getBackendSavedTenders();
        if (isMounted) {
          setSavedTenderIds(saved.map((item) => String(item.tender?.id)).filter(Boolean));
        }
      } catch {
        if (isMounted) setSavedTenderIds(getSavedTenderIds());
      }
    }

    loadSavedTenderIds();
    return () => {
      isMounted = false;
    };
  }, []);

  useEffect(() => {
    function syncSavedTenders(event) {
      setSavedTenderIds(Array.isArray(event.detail) ? event.detail : getSavedTenderIds());
    }

    window.addEventListener(SAVED_TENDERS_EVENT, syncSavedTenders);
    window.addEventListener("storage", syncSavedTenders);
    return () => {
      window.removeEventListener(SAVED_TENDERS_EVENT, syncSavedTenders);
      window.removeEventListener("storage", syncSavedTenders);
    };
  }, []);

  useEffect(() => {
    if (!isFilterOpen) return undefined;
    function closeOnEscape(event) {
      if (event.key === "Escape") setIsFilterOpen(false);
    }
    document.addEventListener("keydown", closeOnEscape);
    return () => document.removeEventListener("keydown", closeOnEscape);
  }, [isFilterOpen]);

  const hasAiScores = useMemo(() => allTenders.some((tender) => tender.aiScore !== null), [allTenders]);

  const options = useMemo(
    () => ({
      locations: uniqueSorted(allTenders.map((tender) => tender.location)),
      states: uniqueSorted(allTenders.map((tender) => tender.state)),
      categories: uniqueSorted(allTenders.map((tender) => tender.category)),
      organizations: uniqueSorted(allTenders.map((tender) => tender.organization)),
      statuses: uniqueSorted(allTenders.map(getMarketplaceStatus)),
    }),
    [allTenders]
  );

  const filteredTenders = useMemo(() => {
    const minValue = Number(filters.minValue);
    const maxValue = Number(filters.maxValue);
    const minAiScore = Number(filters.minAiScore);
    const maxAiScore = Number(filters.maxAiScore);

    const results = allTenders.filter((tender) => {
      const valueMatches =
        (!filters.minValue || (tender.amountValue !== null && tender.amountValue >= minValue)) &&
        (!filters.maxValue || (tender.amountValue !== null && tender.amountValue <= maxValue));
      const scoreMatches =
        (!filters.minAiScore || (tender.aiScore !== null && tender.aiScore >= minAiScore)) &&
        (!filters.maxAiScore || (tender.aiScore !== null && tender.aiScore <= maxAiScore));
      const daysLeft = daysUntil(tender.deadline);
      const amountMatches =
        !valueBand ||
        (tender.amountValue !== null &&
          ((valueBand === "under10" && tender.amountValue < 100000000) ||
            (valueBand === "10to50" && tender.amountValue >= 100000000 && tender.amountValue <= 500000000) ||
            (valueBand === "over50" && tender.amountValue > 500000000)));
      const quickFiltersMatch =
        (!quickFilters.includes("ai") || (tender.aiScore !== null && tender.aiScore >= 80)) &&
        (!quickFilters.includes("closing") || (daysLeft !== null && daysLeft >= 0 && daysLeft <= 30)) &&
        (!quickFilters.includes("green") || /solar|renewable|energy|green|sustain/i.test(`${tender.category} ${tender.title}`));

      return (
        matchesText(tender, searchQuery) &&
        (!filters.location || tender.location === filters.location) &&
        (!filters.state || tender.state === filters.state) &&
        (!filters.category || tender.category === filters.category) &&
        (!filters.organization || tender.organization === filters.organization) &&
        (!filters.status || getMarketplaceStatus(tender) === filters.status) &&
        valueMatches &&
        amountMatches &&
        scoreMatches &&
        quickFiltersMatch &&
        isAfterOrSame(tender.publishedDate, filters.publishedDate) &&
        isBeforeOrSame(tender.deadline, filters.deadlineDate)
      );
    });

    return sortTenders(results, sortBy);
  }, [allTenders, filters, quickFilters, searchQuery, sortBy, valueBand]);

  useEffect(() => {
    setCurrentPage(1);
  }, [filters, searchQuery, valueBand, quickFilters, sortBy, pageSize]);

  const totalPages = Math.max(1, Math.ceil(filteredTenders.length / pageSize));
  const pageTenders = filteredTenders.slice((currentPage - 1) * pageSize, currentPage * pageSize);
  const closingSoonCount = allTenders.filter((tender) => {
    const days = daysUntil(tender.deadline);
    return days !== null && days >= 0 && days <= 30;
  }).length;
  const highMatchCount = allTenders.filter((tender) => tender.aiScore !== null && tender.aiScore >= 80).length;
  const activeFilterCount =
    Object.values(filters).filter(Boolean).length +
    Number(Boolean(searchQuery)) +
    Number(Boolean(valueBand)) +
    quickFilters.length;

  function handleFilterChange(key, value) {
    setFilters((currentFilters) => ({ ...currentFilters, [key]: value }));
  }

  function handleResetFilters() {
    setFilters(initialFilters);
    setSearchQuery("");
    setValueBand("");
    setQuickFilters([]);
    setSortBy("closingSoon");
    setCurrentPage(1);
  }

  function toggleQuickFilter(filter) {
    setQuickFilters((current) => current.includes(filter)
      ? current.filter((item) => item !== filter)
      : [...current, filter]);
  }

  function refreshMarketplace() {
    setRefreshing(true);
    setRefreshKey((current) => current + 1);
    setCurrentPage(1);
  }

  async function handleToggleSaved(id) {
    const tenderId = String(id);
    const wasSaved = savedTenderIds.includes(tenderId);
    const optimistic = wasSaved
      ? savedTenderIds.filter((savedId) => savedId !== tenderId)
      : Array.from(new Set([...savedTenderIds, tenderId]));

    setSavedTenderIds(optimistic);
    setSaveStatus("");

    try {
      if (wasSaved) {
        await removeSavedTender(tenderId);
        removeLocalSavedTender(tenderId);
      } else {
        await saveTender(tenderId);
        saveLocalTender(tenderId);
      }
      setSaveStatus(wasSaved ? "Tender removed from saved list." : "Tender saved to your workspace.");
    } catch {
      setSavedTenderIds(toggleSavedTender(tenderId));
      setSaveStatus("Backend save failed. Saved locally for this browser.");
    }
  }

  return (
    <main className="marketplace-page">
      <div className="marketplace-page__shell">
        <header className="marketplace-hero">
          <div>
            <span className="marketplace-eyebrow"><Sparkles size={15} /> NexTender intelligence</span>
            <h1>Find your next opportunity.</h1>
            <p>Search public tenders, track deadlines, and review each opportunity in one workspace.</p>
          </div>
          <button
            className="marketplace-button marketplace-button--secondary marketplace-refresh"
            type="button"
            onClick={refreshMarketplace}
            disabled={refreshing}
          >
            <RefreshCw size={16} className={refreshing ? "is-spinning" : ""} />
            {refreshing ? "Refreshing…" : "Refresh"}
          </button>
        </header>

        <section className="marketplace-overview" aria-label="Marketplace overview">
          <article className="marketplace-overview-card">
            <span>Opportunities</span>
            <strong>{isLoading ? "—" : allTenders.length.toLocaleString("en-IN")}</strong>
            <small>Available in the live tender feed</small>
          </article>
          <article className="marketplace-overview-card">
            <span>Closing soon</span>
            <strong>{isLoading ? "—" : closingSoonCount.toLocaleString("en-IN")}</strong>
            <small>Deadline within 30 days</small>
          </article>
          <article className="marketplace-overview-card">
            <span>High AI match</span>
            <strong>{isLoading ? "—" : hasAiScores ? highMatchCount.toLocaleString("en-IN") : "—"}</strong>
            <small>{hasAiScores ? "Score of 80% or higher" : "No tenders analyzed yet"}</small>
          </article>
          <article className="marketplace-overview-card">
            <span>Saved tenders</span>
            <strong>{savedTenderIds.length.toLocaleString("en-IN")}</strong>
            <small>In your workspace</small>
          </article>
        </section>

        <section className="marketplace-controls" aria-label="Search and filter tenders">
          <label className="marketplace-search">
            <Search size={19} aria-hidden="true" />
            <input
              type="search"
              placeholder="Search tenders, organizations, locations…"
              value={searchQuery}
              onChange={(event) => setSearchQuery(event.target.value)}
              aria-label="Search tenders"
            />
            {searchQuery && (
              <button type="button" onClick={() => setSearchQuery("")} aria-label="Clear search">
                <X size={16} />
              </button>
            )}
          </label>
          <div className="marketplace-controls__filters">
            <label className="marketplace-select">
              <span className="marketplace-sr-only">Category</span>
              <select value={filters.category} onChange={(event) => handleFilterChange("category", event.target.value)}>
                <option value="">All categories</option>
                {options.categories.map((category) => <option value={category} key={category}>{category}</option>)}
              </select>
            </label>
            <label className="marketplace-select">
              <span className="marketplace-sr-only">Location</span>
              <select value={filters.location} onChange={(event) => handleFilterChange("location", event.target.value)}>
                <option value="">All locations</option>
                {options.locations.map((location) => <option value={location} key={location}>{location}</option>)}
              </select>
            </label>
            <label className="marketplace-select">
              <span className="marketplace-sr-only">Status</span>
              <select value={filters.status} onChange={(event) => handleFilterChange("status", event.target.value)}>
                <option value="">All statuses</option>
                {options.statuses.map((status) => <option value={status} key={status}>{status}</option>)}
              </select>
            </label>
            <button
              className="marketplace-button marketplace-button--secondary marketplace-filter-button"
              type="button"
              onClick={() => setIsFilterOpen(true)}
              aria-haspopup="dialog"
              aria-expanded={isFilterOpen}
            >
              <SlidersHorizontal size={16} />
              Filters
              {activeFilterCount > 0 && <span className="marketplace-filter-count">{activeFilterCount}</span>}
            </button>
          </div>

          <div className="marketplace-quick-filters" aria-label="Quick filters">
            {hasAiScores && (
              <button
                type="button"
                className={quickFilters.includes("ai") ? "is-active" : ""}
                aria-pressed={quickFilters.includes("ai")}
                onClick={() => toggleQuickFilter("ai")}
              >
                <Sparkles size={15} /> High AI match
              </button>
            )}
            <button
              type="button"
              className={quickFilters.includes("closing") ? "is-active" : ""}
              aria-pressed={quickFilters.includes("closing")}
              onClick={() => toggleQuickFilter("closing")}
            >
              <Clock3 size={15} /> Closing soon
            </button>
            <button
              type="button"
              className={quickFilters.includes("green") ? "is-active" : ""}
              aria-pressed={quickFilters.includes("green")}
              onClick={() => toggleQuickFilter("green")}
            >
              <Leaf size={15} /> Green energy
            </button>
          </div>
        </section>

        {(error || saveStatus) && (
          <div className={`marketplace-notice${error ? " is-error" : ""}`} role={error ? "alert" : "status"}>
            <AlertCircle size={17} />
            <span>{error || saveStatus}</span>
            {error && (
              <button type="button" onClick={refreshMarketplace} disabled={refreshing}>
                Try again
              </button>
            )}
          </div>
        )}

        <section className="marketplace-results" aria-labelledby="marketplace-results-title">
          <div className="marketplace-results__header">
            <div>
              <h2 id="marketplace-results-title">Tender opportunities</h2>
              <p>{filteredTenders.length.toLocaleString("en-IN")} results</p>
            </div>
            <label className="marketplace-sort">
              <span>Sort by</span>
              <select value={sortBy} onChange={(event) => setSortBy(event.target.value)}>
                <option value="closingSoon">Deadline: soonest</option>
                <option value="highestValue">Highest value</option>
                {hasAiScores && <option value="highestMatch">Highest AI match</option>}
                <option value="recentlyAdded">Recently published</option>
              </select>
            </label>
          </div>

          {isLoading ? (
            <div className="marketplace-card-grid" aria-label="Loading tenders">
              {Array.from({ length: 6 }, (_, index) => (
                <div className="marketplace-card-skeleton" key={index} aria-hidden="true">
                  <span /><strong /><i /><i /><i />
                </div>
              ))}
            </div>
          ) : pageTenders.length ? (
            <>
              <div className="marketplace-card-grid">
                {pageTenders.map((tender) => (
                  <TenderCard
                    key={tender.key}
                    tender={tender}
                    saved={savedTenderIds.includes(String(tender.id))}
                    onToggleSaved={handleToggleSaved}
                  />
                ))}
              </div>
              <TenderPagination
                currentPage={currentPage}
                totalPages={totalPages}
                totalItems={filteredTenders.length}
                pageSize={pageSize}
                onPageChange={setCurrentPage}
                onPageSizeChange={setPageSize}
              />
            </>
          ) : (
            <div className="marketplace-empty">
              <div className="marketplace-empty__icon"><Filter size={22} /></div>
              <h3>{error ? "Tender feed unavailable" : allTenders.length ? "No matching tenders" : "No tenders available"}</h3>
              <p>
                {error
                  ? "The live tender source could not be reached. Refresh to try again."
                  : allTenders.length
                    ? "Try changing your search or filters to see more opportunities."
                    : "No tenders were returned by the live marketplace feed."}
              </p>
              {activeFilterCount > 0 ? (
                <button className="marketplace-button marketplace-button--secondary" type="button" onClick={handleResetFilters}>
                  <RotateCcw size={16} /> Clear filters
                </button>
              ) : error ? (
                <button className="marketplace-button marketplace-button--primary" type="button" onClick={refreshMarketplace} disabled={refreshing}>
                  <RefreshCw size={16} /> Try again
                </button>
              ) : null}
            </div>
          )}
        </section>
      </div>

      <div
        className={`marketplace-filter-drawer${isFilterOpen ? " is-open" : ""}`}
        aria-hidden={!isFilterOpen}
        inert={!isFilterOpen}
      >
        <button
          className="marketplace-filter-drawer__backdrop"
          type="button"
          onClick={() => setIsFilterOpen(false)}
          aria-label="Close filters"
          tabIndex={isFilterOpen ? 0 : -1}
        />
        <div className="marketplace-filter-drawer__panel">
          <FilterPanel
            filters={filters}
            options={options}
            hasAiScores={hasAiScores}
            onFilterChange={handleFilterChange}
            onReset={handleResetFilters}
            onClose={() => setIsFilterOpen(false)}
          />
        </div>
      </div>
    </main>
  );
}
