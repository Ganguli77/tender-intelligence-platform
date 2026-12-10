import { AlertTriangle, CalendarClock, Check, FileClock, Plus, RefreshCw, ShieldCheck, Trash2, UsersRound, X } from "lucide-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import { useNavigate } from "react-router-dom";
import api, { getApiErrorMessage } from "../services/api";
import {
  closeTenderById,
  getBidPermissionRequests,
  publishTenderById,
  reviewBidPermissionRequest,
} from "../api/tenders";
import "./AdminDashboard.css";

const emptyDashboard = {
  totalUsers: 0,
  activeTenders: 0,
  expiredTenders: 0,
  newTendersToday: 0,
  recentUsers: [],
  recentTenders: [],
};

function formatDate(value) {
  if (!value) return "Not set";
  return new Intl.DateTimeFormat("en", { month: "short", day: "numeric", year: "numeric" }).format(new Date(value));
}

function isPastDeadline(value) {
  if (!value) return false;
  const deadline = new Date(`${value}T00:00:00`);
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  return !Number.isNaN(deadline.getTime()) && deadline < today;
}

function canApprovePermission(tender) {
  const status = String(tender.status || "").trim().toUpperCase();
  return status !== "DRAFT" && status !== "CLOSED" && !isPastDeadline(tender.deadline);
}

export default function AdminDashboard() {
  const navigate = useNavigate();
  const [dashboard, setDashboard] = useState(emptyDashboard);
  const [users, setUsers] = useState([]);
  const [tenders, setTenders] = useState([]);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState("");
  const [permissionRequestsByTender, setPermissionRequestsByTender] = useState({});
  const [openRequestsTenderId, setOpenRequestsTenderId] = useState(null);
  const [permissionRequestsLoading, setPermissionRequestsLoading] = useState(false);
  const [permissionActionId, setPermissionActionId] = useState(null);

  const loadDashboard = useCallback(async ({ background = false, ignoreRef } = {}) => {
    if (background) {
      setRefreshing(true);
    } else {
      setLoading(true);
    }
    setError("");

    try {
      const response = await api.get("/admin/dashboard");
      const [usersResponse, tendersResponse] = await Promise.all([
        api.get("/admin/users"),
        api.get("/admin/tenders"),
      ]);
      if (!ignoreRef?.current) {
        setDashboard({ ...emptyDashboard, ...response.data });
        setUsers(Array.isArray(usersResponse.data) ? usersResponse.data : []);
        setTenders(Array.isArray(tendersResponse.data) ? tendersResponse.data : []);
      }
    } catch (err) {
      if (!ignoreRef?.current) {
        setError(getApiErrorMessage(err, "Unable to load admin dashboard."));
      }
    } finally {
      if (!ignoreRef?.current) {
        setLoading(false);
        setRefreshing(false);
      }
    }
  }, []);

  useEffect(() => {
    let ignore = false;

    async function loadInitialDashboard() {
      try {
        const response = await api.get("/admin/dashboard");
        const [usersResponse, tendersResponse] = await Promise.all([
          api.get("/admin/users"),
          api.get("/admin/tenders"),
        ]);
        if (!ignore) {
          setDashboard({ ...emptyDashboard, ...response.data });
          setUsers(Array.isArray(usersResponse.data) ? usersResponse.data : []);
          setTenders(Array.isArray(tendersResponse.data) ? tendersResponse.data : []);
          setError("");
        }
      } catch (err) {
        if (!ignore) {
          setError(getApiErrorMessage(err, "Unable to load admin dashboard."));
        }
      } finally {
        if (!ignore) {
          setLoading(false);
        }
      }
    }

    loadInitialDashboard();
    return () => {
      ignore = true;
    };
  }, []);

  async function refreshDashboard() {
    try {
      await loadDashboard({ background: true });
    } finally {
      setRefreshing(false);
    }
  }

  async function toggleUserRole(user) {
    const nextRole = user.role === "ADMIN" ? "USER" : "ADMIN";
    await api.put(`/admin/users/${user.id}`, { role: nextRole });
    await loadDashboard({ background: true });
  }

  async function deleteTender(id) {
    if (!window.confirm("Delete this tender?")) return;
    await api.delete(`/admin/tenders/${id}`);
    await loadDashboard({ background: true });
  }

  async function publishTender(id) {
    try {
      await publishTenderById(id);
      await loadDashboard({ background: true });
    } catch (actionError) {
      setError(getApiErrorMessage(actionError, "Unable to publish tender."));
    }
  }

  async function closeTender(id) {
    if (!window.confirm("Close this tender? It will no longer accept bids.")) return;
    try {
      await closeTenderById(id);
      await loadDashboard({ background: true });
    } catch (actionError) {
      setError(getApiErrorMessage(actionError, "Unable to close tender."));
    }
  }

  async function togglePermissionRequests(tenderId) {
    if (openRequestsTenderId === tenderId) {
      setOpenRequestsTenderId(null);
      return;
    }

    setOpenRequestsTenderId(tenderId);
    if (Object.prototype.hasOwnProperty.call(permissionRequestsByTender, tenderId)) return;

    setPermissionRequestsLoading(true);
    setError("");
    try {
      const requests = await getBidPermissionRequests(tenderId);
      setPermissionRequestsByTender((current) => ({ ...current, [tenderId]: requests }));
    } catch (requestError) {
      setError(getApiErrorMessage(requestError, "Unable to load bid permission requests."));
    } finally {
      setPermissionRequestsLoading(false);
    }
  }

  async function reviewPermissionRequest(tenderId, requestId, decision) {
    setPermissionActionId(requestId);
    setError("");
    try {
      const updatedRequest = await reviewBidPermissionRequest(tenderId, requestId, decision);
      setPermissionRequestsByTender((current) => ({
        ...current,
        [tenderId]: (current[tenderId] || []).map((request) =>
          request.id === requestId ? updatedRequest : request
        ),
      }));
    } catch (reviewError) {
      setError(getApiErrorMessage(reviewError, "Unable to update this permission request."));
    } finally {
      setPermissionActionId(null);
    }
  }

  const stats = useMemo(
    () => [
      { label: "Total Users", value: dashboard.totalUsers, icon: UsersRound },
      { label: "Active Tenders", value: dashboard.activeTenders, icon: ShieldCheck },
      { label: "Expired Tenders", value: dashboard.expiredTenders, icon: FileClock },
      { label: "New Tenders Today", value: dashboard.newTendersToday, icon: CalendarClock },
    ],
    [dashboard],
  );

  return (
    <section className="admin-dashboard">
      <div className="admin-dashboard__hero">
        <div>
          <span className="eyebrow">Admin Command Center</span>
          <h1>Platform intelligence at a glance.</h1>
          <p>Monitor users, tender freshness, and operational activity from a protected ADMIN workspace.</p>
        </div>
        <button
          className="admin-refresh-button"
          type="button"
          onClick={() => navigate("/tenders/add")}
        >
          <Plus size={17} />
          Create Tender
        </button>
        <button
          className="admin-refresh-button"
          type="button"
          onClick={refreshDashboard}
          disabled={refreshing}
        >
          <RefreshCw size={17} />
          {refreshing ? "Refreshing" : "Refresh"}
        </button>
      </div>

      {error ? (
        <div className="admin-dashboard__error">
          <AlertTriangle size={18} />
          {error}
        </div>
      ) : null}

      <div className="admin-dashboard__stats">
        {stats.map(({ label, value, icon: Icon }) => (
          <article className="admin-stat" key={label}>
            <span>
              <Icon size={20} />
            </span>
            <small>{label}</small>
            <strong>{loading ? "..." : value}</strong>
          </article>
        ))}
      </div>

      <div className="admin-dashboard__grid">
        <section className="admin-panel">
          <div className="admin-panel__header">
            <h2>Recent User Registrations</h2>
          </div>
          <div className="admin-table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Email</th>
                  <th>Role</th>
                  <th>Joined</th>
                </tr>
              </thead>
              <tbody>
                {users.length ? (
                  users.map((user) => (
                    <tr key={user.id || user.email}>
                      <td>{user.name || "Unnamed"}</td>
                      <td>{user.email || "No email"}</td>
                      <td><span className="admin-role">{user.role}</span></td>
                      <td>
                        <button className="admin-mini-button" type="button" onClick={() => toggleUserRole(user)}>
                          Make {user.role === "ADMIN" ? "USER" : "ADMIN"}
                        </button>
                      </td>
                    </tr>
                  ))
                ) : (
                  <tr>
                    <td colSpan="4">No users found.</td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </section>

        <section className="admin-panel">
          <div className="admin-panel__header">
            <h2>Recent Tenders</h2>
          </div>
          <div className="admin-table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Title</th>
                  <th>Organization</th>
                  <th>Status</th>
                  <th>Deadline</th>
                </tr>
              </thead>
              <tbody>
                {tenders.length ? (
                  tenders.map((tender) => (
                    <tr key={tender.id || tender.title}>
                      <td>{tender.title}</td>
                      <td>{tender.organization}</td>
                      <td><span className="admin-role">{tender.status || "Open"}</span></td>
                      <td>
                        <span>{formatDate(tender.deadline)}</span>
                        <button className="admin-mini-button" type="button" onClick={() => navigate(`/tenders/${tender.id}/edit`)}>Edit</button>
                        {String(tender.status || "").trim().toUpperCase() === "DRAFT" && !isPastDeadline(tender.deadline) && (
                          <button className="admin-mini-button" type="button" onClick={() => publishTender(tender.id)}>Publish</button>
                        )}
                        {["PUBLISHED", "OPEN", "ACTIVE"].includes(String(tender.status || "OPEN").trim().toUpperCase()) && (
                          <button className="admin-mini-button" type="button" onClick={() => closeTender(tender.id)}>Close</button>
                        )}
                        {tender.submissionMode === "PLATFORM" ? (
                          <button className="admin-mini-button" type="button" onClick={() => togglePermissionRequests(tender.id)}>
                            {openRequestsTenderId === tender.id ? "Hide requests" : "Bid permission requests"}
                          </button>
                        ) : null}
                        <button className="admin-icon-danger" type="button" onClick={() => deleteTender(tender.id)} title="Delete tender">
                          <Trash2 size={15} />
                        </button>
                        {openRequestsTenderId === tender.id ? (
                          <div className="admin-request-list">
                            {permissionRequestsLoading ? <p>Loading permission requests...</p> : null}
                            {!permissionRequestsLoading && !permissionRequestsByTender[tender.id]?.length ? <p>No permission requests for this tender.</p> : null}
                            {permissionRequestsByTender[tender.id]?.map((request) => (
                              <div className="admin-request-item" key={request.id}>
                                <span><strong>{request.requesterName || "Tender user"}</strong> · {request.requesterEmail || "Account email unavailable"}</span>
                                <span className="admin-role">{request.status}</span>
                                {request.status === "PENDING" ? (
                                  <>
                                    {canApprovePermission(tender) ? <button className="admin-mini-button" type="button" disabled={permissionActionId === request.id} onClick={() => reviewPermissionRequest(tender.id, request.id, "approve")}><Check size={14} /> Approve</button> : <small>Tender is closed or expired.</small>}
                                    <button className="admin-mini-button" type="button" disabled={permissionActionId === request.id} onClick={() => reviewPermissionRequest(tender.id, request.id, "reject")}><X size={14} /> Reject</button>
                                  </>
                                ) : null}
                              </div>
                            ))}
                          </div>
                        ) : null}
                      </td>
                    </tr>
                  ))
                ) : (
                  <tr>
                    <td colSpan="4">No tenders found.</td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </section>
      </div>
    </section>
  );
}
