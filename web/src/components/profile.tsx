"use client";
import { academicSession } from "@/lib/academic-session";
import { useState, useEffect } from "react";
import { useQueryClient } from "@tanstack/react-query";
import {
  Shield,
  Bell,
  ArrowLeft,
  LogOut,
  ChevronRight,
  UserRoundPen,
  Smartphone,
  GraduationCap,
  LayoutGrid,
  Eye,
  Droplets,
  MapPin,
  Phone,
  Copy,
  Check,
  Code2,
  AlertCircle,
  RefreshCw,
  ChevronDown,
  Bus,
  Menu,
  Users,
  HardDrive,
} from "lucide-react";
import { R2StorageModal } from "./r2-storage-modal";
import { rpc, type Row } from "@/lib/api";
import { openAndroidInstallPrompt, isAndroidMobileDevice } from "./android-install-popup";
import type { Context } from "./app";
import { Avatar, Form, Modal, ErrorBox, Switch } from "./ui";
import { enablePush, removePush, restorePush } from "@/lib/push";
import { pushEnabled as isPushEnabled, pushRegistrationState } from "@/lib/push-state";
import { InstallWebApp } from "./install-web-app";
import { AboutDeveloper } from "./about-developer";

export function ProfileForm({
  profile,
  done,
}: {
  profile: Row;
  done: (p: Row) => void;
}) {
  return (
    <Form
      fields={[
        {
          name: "target_mobile",
          label: "Mobile number",
          type: "tel",
          required: true,
          value: profile.mobile_number,
          placeholder: "01XXXXXXXXX or +880…",
        },
        {
          name: "target_town",
          label: "Home town",
          required: true,
          value: profile.home_town,
          placeholder: "e.g. Tangail, Dhaka, Chattogram",
        },
        {
          name: "target_blood",
          label: "Blood group",
          required: true,
          value: profile.blood_group || "Unknown",
          options: [
            "A+",
            "A-",
            "B+",
            "B-",
            "AB+",
            "AB-",
            "O+",
            "O-",
            "Unknown",
          ].map((value) => ({ value, label: value })),
        },
      ]}
      label="Save profile"
      submit={async (d) =>
        done(
          await rpc("save_profile_details", {
            ...d,
            target_residence: profile.current_residence || null,
          })
        )
      }
    />
  );
}

export function Profile({
  ctx,
  theme,
  setTheme,
  signOut,
}: {
  ctx: Context;
  theme: string;
  setTheme: (s: string) => void;
  signOut: () => Promise<void>;
}) {
  const qc = useQueryClient();
  const [editing, setEditing] = useState(false),
    [developerOpen, setDeveloperOpen] = useState(false),
    [storageOpen, setStorageOpen] = useState(false),
    [receiptsEnabled, setReceiptsEnabled] = useState(true),
    [receiptsBusy, setReceiptsBusy] = useState(false),
    [pushEnabled, setPushEnabled] = useState(false),
    [pushBusy, setPushBusy] = useState(false),
    [pushStatus, setPushStatus] = useState("pending"),
    [error, setError] = useState<unknown>(null),
    [copiedId, setCopiedId] = useState(false),
    [copiedField, setCopiedField] = useState<string | null>(null),
    [subView, setSubView] = useState<"settings" | "profile">("settings");

  const copyInfoRow = (label: string, value?: string | null) => {
    const clean = String(value || "").trim();
    if (!clean) return;
    navigator.clipboard?.writeText(clean);
    setCopiedField(label);
    setTimeout(() => setCopiedField(null), 1600);
  };

  useEffect(() => {
    const checkHash = () => {
      const h = location.hash.slice(1).split("/")[0];
      if (h === "profile") setSubView("profile");
      else if (h === "settings") setSubView("settings");
    };
    checkHash();
    window.addEventListener("hashchange", checkHash);
    window.addEventListener("popstate", checkHash);
    return () => {
      window.removeEventListener("hashchange", checkHash);
      window.removeEventListener("popstate", checkHash);
    };
  }, []);

  useEffect(() => {
    if (!ctx.owner) return;
    rpc<{ read_receipts_enabled?: boolean }>("owner_preferences")
      .then((res) => {
        if (typeof res?.read_receipts_enabled === "boolean") {
          setReceiptsEnabled(res.read_receipts_enabled);
        }
      })
      .catch(() => {});
  }, [ctx.owner]);

  useEffect(() => {
    const update = () => {
      setPushEnabled(isPushEnabled(ctx.user));
      setPushStatus(pushRegistrationState(ctx.user));
    };
    update();
    window.addEventListener("focus", update);
    window.addEventListener("classmate:push-state", update);
    return () => {
      window.removeEventListener("focus", update);
      window.removeEventListener("classmate:push-state", update);
    };
  }, [ctx.user]);

  const copyStudentId = () => {
    if (!ctx.profile.student_id) return;
    navigator.clipboard?.writeText(ctx.profile.student_id);
    setCopiedId(true);
    setTimeout(() => setCopiedId(false), 2000);
  };

  const role = ctx.owner
    ? "Owner"
    : ctx.profile.is_cr
      ? "Class representative"
      : ctx.profile.role === "teacher"
        ? "Teacher"
        : "Student";

  const isProfileComplete =
    Boolean(ctx.profile.mobile_number) &&
    Boolean(ctx.profile.home_town) &&
    Boolean(ctx.profile.blood_group && ctx.profile.blood_group !== "Unknown");

  const homeBatch = ctx.batches?.find((b) => b.id === ctx.profile.batch_id);
  const activeBatch = ctx.batches?.find((b) => b.id === ctx.batch) || ctx.batchInfo;
  const isDifferentBatch = Boolean(ctx.batch && ctx.profile.batch_id && ctx.batch !== ctx.profile.batch_id);
  const displayBatch = (ctx.profile.role === "student" && homeBatch) ? homeBatch : activeBatch;

  const deptCode = displayBatch?.departments?.code?.toUpperCase() || (displayBatch?.institution?.short_name || "CAMPUS");
  const batchNum = displayBatch?.batch_number ? `Batch ${displayBatch.batch_number}` : "";
  const batchValue = batchNum ? `${deptCode} · ${batchNum}` : deptCode;
  const batchSession = displayBatch?.academic_session
    ? `Session ${academicSession(displayBatch.academic_session)}`
    : "Academic Program";
  const batchLabelTitle = isDifferentBatch ? "ACTIVE BATCH" : "DEPARTMENT";

  const isTeacherOnly = ctx.profile.role === "teacher" && !ctx.owner;

  if (isTeacherOnly) {
    return (
      <div className="profile-screen">
        <div className="page-heading">
          <div className="page-heading-left">
            {ctx.openDrawer && (
              <button
                type="button"
                className="icon hamburger-btn"
                aria-label="Open navigation menu"
                onClick={ctx.openDrawer}
              >
                <Menu size={22} strokeWidth={2.2} />
              </button>
            )}
            <div>
              <span className="eyebrow">YOUR ACCOUNT</span>
              <h1>Profile</h1>
              <p className="profile-mobile">Your faculty identity</p>
            </div>
          </div>
        </div>

        <section className="card profile-hero-card-android">
          <div className="profile-hero-banner" />

          <div className="profile-hero-avatar-anchor">
            <div className="profile-hero-avatar-ring">
              <Avatar name={ctx.profile.full_name} url={ctx.profile.avatar_url} />
            </div>
          </div>

          <h2 className="profile-hero-name">{ctx.profile.full_name}</h2>

          <div className="profile-hero-badge-row">
            <span className="profile-role-badge teacher">TEACHER</span>
          </div>

          <div className="profile-hero-subinfo">
            <span>{ctx.profile.email}</span>
          </div>
        </section>

        <ErrorBox error={error} />
      </div>
    );
  }

  return (
    <div className="profile-screen">
      {/* MOBILE-ONLY TELEGRAM-STYLE SINGLE-PAGE PROFILE (exact Android parity) */}
      {subView !== "settings" && (
        <div className="cm-mobile-only cm-tg-profile">
          <div className="cm-tg-hero">
            <div className="cm-tg-avatar">
              <Avatar name={ctx.profile.full_name} url={ctx.profile.avatar_url} />
            </div>
            <h2 className="cm-tg-name">{ctx.profile.full_name}</h2>
            <span className="cm-tg-role">
              {ctx.owner ? "Admin" : ctx.profile.is_cr ? "CR" : ctx.profile.role === "teacher" ? "Faculty" : "Student"}
            </span>
          </div>

          <div className="cm-tg-actions">
            {ctx.profile.role !== "teacher" && (
              <button type="button" className="cm-tg-action-pill" onClick={() => setEditing(true)}>
                <UserRoundPen size={18} />
                <span>Edit Info</span>
              </button>
            )}
            <button
              type="button"
              className="cm-tg-action-pill"
              onClick={() => {
                setSubView("settings");
                history.replaceState({}, "", "/#settings");
              }}
            >
              <LayoutGrid size={18} />
              <span>Settings</span>
            </button>
          </div>

          <div className="cm-tg-section">
            <span className="cm-tg-section-label">Info</span>
            <div className="cm-tg-card">
              {[
                { label: "Student ID", value: ctx.profile.student_id },
                { label: "Email", value: ctx.profile.email },
                {
                  label: "Batch & Session",
                  value: (() => {
                    const b = ctx.batchInfo as any;
                    const code = b?.departments?.code?.toUpperCase() || "CSE";
                    const num = b?.batch_number ? `${code} Batch ${b.batch_number}` : "";
                    const sess = b?.academic_session ? `Session ${academicSession(b.academic_session)}` : "";
                    return [num, sess].filter(Boolean).join(" · ");
                  })(),
                },
                { label: "Blood Group", value: ctx.profile.blood_group },
                { label: "Mobile", value: ctx.profile.mobile_number },
                { label: "Home Town", value: ctx.profile.home_town },
              ]
                .filter((r) => Boolean(r.value && String(r.value).trim()))
                .map((row, idx, arr) => (
                  <button
                    key={row.label}
                    type="button"
                    className={`cm-tg-info-row ${idx < arr.length - 1 ? "divided" : ""}`}
                    onClick={() => copyInfoRow(row.label, row.value)}
                  >
                    <div className="cm-tg-info-text">
                      <strong>{row.value}</strong>
                      <small>{row.label}</small>
                    </div>
                    {copiedField === row.label ? (
                      <span className="cm-tg-copied">Copied</span>
                    ) : null}
                  </button>
                ))}
            </div>
          </div>

          {(ctx.owner || ctx.profile.is_cr) && (
            <div className="cm-tg-section">
              <span className="cm-tg-section-label">Administration</span>
              <div className="cm-tg-card">
                <button
                  type="button"
                  className="cm-tg-info-row divided"
                  onClick={() => {
                    location.hash = "#admin-attendance";
                  }}
                >
                  <div className="cm-tg-info-text">
                    <strong>Manage Attendance</strong>
                    <small>Start sessions &amp; RFID rosters</small>
                  </div>
                  <ChevronRight size={16} />
                </button>
                {ctx.owner && (
                  <button
                    type="button"
                    className="cm-tg-info-row"
                    onClick={() => {
                      location.hash = "#manage";
                    }}
                  >
                    <div className="cm-tg-info-text">
                      <strong>Batch Administration</strong>
                      <small>Manage batches, semesters &amp; courses</small>
                    </div>
                    <ChevronRight size={16} />
                  </button>
                )}
              </div>
            </div>
          )}
        </div>
      )}

      {subView === "profile" ? (
        <div className="cm-desktop-only-profile">
          <div className="page-heading">
            <button
              type="button"
              className="profile-back-btn"
              onClick={() => {
                if (history.state?.classmateProfileSubView === "profile") {
                  history.back();
                } else {
                  setSubView("settings");
                  history.replaceState({}, "", "/#settings");
                }
              }}
            >
              <ArrowLeft size={16} /> Back to Settings
            </button>
            <div style={{ marginTop: "0.5rem" }}>
              <span className="eyebrow">YOUR ACCOUNT</span>
              <h1>Profile</h1>
              <p className="profile-mobile">Your academic identity and preferences</p>
            </div>
          </div>

      {/* 1. HERO IDENTITY CARD (MATCHED WITH ANDROID) */}
      <section className="card profile-hero-card-android">
        <div className="profile-hero-banner" />
        {ctx.profile.role !== "teacher" && (
          <button
            type="button"
            className="profile-hero-edit-top-btn"
            onClick={() => setEditing(true)}
            title="Edit Profile"
            aria-label="Edit Profile"
          >
            <UserRoundPen size={18} />
          </button>
        )}

        <div className="profile-hero-avatar-anchor">
          <div className="profile-hero-avatar-ring">
            <Avatar name={ctx.profile.full_name} url={ctx.profile.avatar_url} />
          </div>
        </div>

        <h2 className="profile-hero-name">{ctx.profile.full_name}</h2>

        <div className="profile-hero-badge-row">
          <span
            className={`profile-role-badge ${
              ctx.owner
                ? "owner"
                : ctx.profile.is_cr
                  ? "cr"
                  : ctx.profile.role === "teacher"
                    ? "teacher"
                    : "student"
            }`}
          >
            {role.toUpperCase()}
          </span>
        </div>

        <div
          className="profile-hero-subinfo"
          onClick={copyStudentId}
          role="button"
          tabIndex={0}
          title="Click to copy Student ID"
        >
          <span>
            {ctx.profile.student_id ? `${ctx.profile.student_id} · ` : ""}
            {ctx.profile.email}
          </span>
          {ctx.profile.student_id &&
            (copiedId ? (
              <Check size={13} className="copied" />
            ) : (
              <Copy size={13} />
            ))}
        </div>

        {/* Unified 2x2 Inset Grid inside Hero Card */}
        {ctx.profile.role !== "teacher" && (
          <div className="profile-hero-inset-grid">
            {/* Blood Group Tile */}
            <div
              className={`hero-inset-tile blood ${!ctx.profile.blood_group || ctx.profile.blood_group === "Unknown" ? "empty" : ""}`}
              onClick={() => {
                if (!ctx.profile.blood_group || ctx.profile.blood_group === "Unknown") {
                  setEditing(true);
                } else {
                  location.hash = "friends/blood";
                }
              }}
              role="button"
              tabIndex={0}
            >
              <div className="hero-inset-icon blood">
                <Droplets size={17} />
              </div>
              <div className="hero-inset-info">
                <span className="hero-inset-label">BLOOD GROUP</span>
                <strong className="hero-inset-value">
                  {ctx.profile.blood_group && ctx.profile.blood_group !== "Unknown"
                    ? ctx.profile.blood_group
                    : "Not set"}
                </strong>
                <small className="hero-inset-sub">
                  {ctx.profile.blood_group && ctx.profile.blood_group !== "Unknown"
                    ? "Tap for Blood Network"
                    : "Add to help batchmates"}
                </small>
              </div>
            </div>

            {/* Department & Batch Tile */}
            <div
              className="hero-inset-tile academic"
              onClick={() => setEditing(true)}
              role="button"
              tabIndex={0}
            >
              <div className="hero-inset-icon academic">
                <GraduationCap size={17} />
              </div>
              <div className="hero-inset-info">
                <span className="hero-inset-label">{batchLabelTitle}</span>
                <strong className="hero-inset-value">{batchValue}</strong>
                <small className="hero-inset-sub">{batchSession}</small>
              </div>
            </div>

            {/* Home Town Tile */}
            <div
              className="hero-inset-tile location"
              onClick={() => setEditing(true)}
              role="button"
              tabIndex={0}
            >
              <div className="hero-inset-icon location">
                <MapPin size={17} />
              </div>
              <div className="hero-inset-info">
                <span className="hero-inset-label">HOME TOWN</span>
                <strong className="hero-inset-value">
                  {ctx.profile.home_town || "Not specified"}
                </strong>
                <small className="hero-inset-sub">
                  {ctx.profile.current_residence || (ctx.profile.home_town ? "District origin" : "Tap to add hometown")}
                </small>
              </div>
            </div>

            {/* Mobile Number Tile */}
            <div
              className="hero-inset-tile contact"
              onClick={() => setEditing(true)}
              role="button"
              tabIndex={0}
            >
              <div className="hero-inset-icon contact">
                <Phone size={17} />
              </div>
              <div className="hero-inset-info">
                <span className="hero-inset-label">MOBILE NUMBER</span>
                <strong className="hero-inset-value phone-value">
                  {ctx.profile.mobile_number || "Not specified"}
                </strong>
                <small className="hero-inset-sub">
                  {ctx.profile.mobile_number ? "Shared with batch directory" : "Tap to add contact"}
                </small>
              </div>
            </div>
          </div>
        )}
      </section>

      {/* BLOOD EMERGENCY NETWORK ENTRY */}
      {ctx.profile.role !== "teacher" && (
        <div
          className="card profile-blood-emergency-card"
          onClick={() => {
            location.hash = "friends/blood";
          }}
          role="button"
          tabIndex={0}
        >
          <div className="emergency-icon-box">
            <Droplets size={22} />
          </div>
          <div className="emergency-info">
            <div className="emergency-title-row">
              <h4>Blood Emergency Requests</h4>
              <span className="emergency-badge">Campus Network</span>
            </div>
            <p>Find donors across batches or create an urgent blood request</p>
          </div>
          <ChevronRight size={18} className="emergency-arrow" />
        </div>
      )}

      {/* Incomplete profile callout nudge */}
      {ctx.profile.role !== "teacher" && !isProfileComplete && (
        <div className="profile-nudge-card">
          <div className="profile-nudge-content">
            <AlertCircle size={20} className="nudge-icon" />
            <div>
              <strong>Complete your profile details</strong>
              <p>Add your blood group and mobile number to connect with your batchmates.</p>
            </div>
          </div>
          <button className="primary compact" onClick={() => setEditing(true)}>
            Complete Profile
          </button>
        </div>
      )}
        </div>
      ) : (
        <>
          <div className="page-heading" style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
            <div className="page-heading-left">
              {ctx.openDrawer && (
                <button
                  type="button"
                  className="icon hamburger-btn"
                  aria-label="Open navigation menu"
                  onClick={ctx.openDrawer}
                >
                  <Menu size={22} strokeWidth={2.2} />
                </button>
              )}
              <div>
                <h1>Settings</h1>
                <p className="profile-mobile">Preferences, management and system controls</p>
              </div>
            </div>
            <button
              type="button"
              className="settings-profile-launcher"
              onClick={() => {
                setSubView("profile");
                history.pushState({ classmateProfileSubView: "profile" }, "", "/#profile");
              }}
              title="View Profile"
            >
              <div className="settings-profile-launcher-avatar">
                <Avatar name={ctx.profile.full_name} url={ctx.profile.avatar_url} />
              </div>
              <span className="settings-profile-launcher-label">Profile</span>
            </button>
          </div>

          {/* 1. ACCOUNT */}
          <h3 className="profile-label">ACCOUNT</h3>
          <section className="card settings-group-card">
            {ctx.profile.role !== "teacher" && (
              <button className="settings-row" onClick={() => setEditing(true)}>
                <div className="setting-icon-box blue">
                  <UserRoundPen size={18} />
                </div>
                <div className="settings-row-text">
                  <span>Edit Profile Information</span>
                  <small>Update contact number, blood group, and hometown</small>
                </div>
                <ChevronRight size={18} className="chevron" />
              </button>
            )}

            <div className="settings-row settings-batch-row">
              <div className="settings-batch-header">
                <div className="setting-icon-box purple">
                  <GraduationCap size={18} />
                </div>
                <div className="settings-row-text">
                  <span>{!ctx.owner && ctx.profile.role === "student" ? "Your Academic Batch" : "Switch Active Batch"}</span>
                  <small>{!ctx.owner && ctx.profile.role === "student" ? "Your enrolled academic batch" : "Active workspace and notice scope"}</small>
                </div>
              </div>
              <div className="settings-batch-select-wrap">
                <select
                  aria-label="Profile batch"
                  className="settings-batch-select"
                  value={ctx.batch}
                  disabled={!ctx.owner && ctx.profile.role === "student"}
                  onChange={(e) => ctx.changeBatch?.(e.target.value)}
                >
                  {(ctx.batches || [ctx.batchInfo]).map((b) => (
                    <option key={b.id} value={b.id}>
                      {b.departments?.code?.toUpperCase()} {b.batch_number ? `Batch ${b.batch_number}` : ""} · Session {academicSession(b.academic_session)}
                    </option>
                  ))}
                </select>
                {(ctx.owner || ctx.profile.role !== "student") && <ChevronDown size={16} className="settings-batch-select-chevron" />}
              </div>
            </div>

            {(ctx.owner || ctx.profile.is_cr || ctx.profile.role === "teacher") && (
              <button className="settings-row" onClick={ctx.manage}>
                <div className="setting-icon-box emerald">
                  {ctx.profile.role === "teacher" ? <Shield size={18} /> : <LayoutGrid size={18} />}
                </div>
                <div className="settings-row-text">
                  <span>{ctx.profile.role === "teacher" ? "Teaching Tools" : "Batch Administration"}</span>
                  <small>
                    {ctx.profile.role === "teacher"
                      ? "Assigned courses and teaching resources"
                      : "Manage timetable, members and batch settings"}
                  </small>
                </div>
                <ChevronRight size={18} className="chevron" />
              </button>
            )}
          </section>

          {/* 2. CAMPUS & DIRECTORY */}
          {(Boolean(ctx.transit) || ctx.profile.role !== "teacher") && (
            <>
              <h3 className="profile-label">CAMPUS &amp; DIRECTORY</h3>
              <section className="card settings-group-card">
                {Boolean(ctx.transit) && (
                  <button
                    type="button"
                    className="settings-row"
                    onClick={() => {
                      if (ctx.transit) ctx.transit();
                      else location.hash = "transit";
                    }}
                  >
                    <div className="setting-icon-box cyan">
                      <Bus size={18} />
                    </div>
                    <div className="settings-row-text">
                      <span>{((ctx.batchInfo?.institution as Row)?.short_name as string) || "Campus"} Bus Transit</span>
                      <small>Live bus radar, stoppage routes &amp; schedules</small>
                    </div>
                    <ChevronRight size={18} className="chevron" />
                  </button>
                )}

                {ctx.profile.role !== "teacher" && (
                  <button
                    type="button"
                    className="settings-row"
                    onClick={() => {
                      if (ctx.onNavigateTab) ctx.onNavigateTab("friends");
                      else location.hash = "batch";
                    }}
                  >
                    <div className="setting-icon-box emerald">
                      <Users size={18} />
                    </div>
                    <div className="settings-row-text">
                      <span>Batch</span>
                      <small>Batchmates directory, Blood Network &amp; Batch Fund</small>
                    </div>
                    <ChevronRight size={18} className="chevron" />
                  </button>
                )}

                {ctx.profile.role !== "teacher" && (
                  <button
                    type="button"
                    className="settings-row"
                    onClick={() => {
                      if (ctx.teachers) ctx.teachers();
                      else location.hash = "teachers";
                    }}
                  >
                    <div className="setting-icon-box blue">
                      <GraduationCap size={18} />
                    </div>
                    <div className="settings-row-text">
                      <span>Teachers Directory</span>
                      <small>Faculty profiles, designations &amp; contact details</small>
                    </div>
                    <ChevronRight size={18} className="chevron" />
                  </button>
                )}
              </section>
            </>
          )}

          {/* 3. NOTIFICATIONS & PRIVACY */}
          <h3 className="profile-label">NOTIFICATIONS &amp; PRIVACY</h3>
          <section className="card settings-group-card">
            {ctx.profile.role !== "teacher" && (
              <div className="settings-row">
                <div className="setting-icon-box amber">
                  <Bell size={18} />
                </div>
                <div className="settings-row-text">
                  <div className="settings-row-title-with-pill">
                    <span>Push Notifications</span>
                    <span
                      className={`status-pill ${
                        pushEnabled
                          ? pushStatus === "error"
                            ? "danger"
                            : "active"
                          : "muted"
                      }`}
                    >
                      {pushEnabled
                        ? pushStatus === "error"
                          ? "Connection Error"
                          : "Active"
                        : "Disabled"}
                    </span>
                  </div>
                  <small>Instant notifications for academic notices and reminders</small>
                </div>
                <Switch
                  label="Push notifications"
                  checked={pushEnabled}
                  disabled={pushBusy}
                  onChange={async () => {
                    setPushBusy(true);
                    setError(null);
                    try {
                      if (pushEnabled) {
                        await removePush(ctx.user);
                        setPushEnabled(false);
                      } else {
                        await enablePush(ctx.user);
                        setPushEnabled(true);
                      }
                    } catch (e) {
                      setError(e);
                    } finally {
                      setPushBusy(false);
                    }
                  }}
                />
              </div>
            )}

            {ctx.profile.role !== "teacher" && pushEnabled && pushStatus === "error" && (
              <button
                className="settings-sub-action"
                disabled={pushBusy}
                onClick={async () => {
                  setPushBusy(true);
                  setError(null);
                  try {
                    await restorePush(ctx.user);
                  } catch (e) {
                    setError(e);
                  } finally {
                    setPushBusy(false);
                  }
                }}
              >
                <RefreshCw size={15} />
                <span>Retry notification connection</span>
              </button>
            )}

            {ctx.owner && (
              <div className="settings-row">
                <div className="setting-icon-box cyan">
                  <Eye size={18} />
                </div>
                <div className="settings-row-text">
                  <span>Notice Read Receipts</span>
                  <small>
                    {receiptsEnabled
                      ? "Recording your reads on notices"
                      : "Silent mode — your reads are not published"}
                  </small>
                </div>
                <Switch
                  label="Notice read receipts"
                  checked={receiptsEnabled}
                  disabled={receiptsBusy}
                  onChange={async (nextState) => {
                    setReceiptsBusy(true);
                    setError(null);
                    try {
                      const res = await rpc<{ read_receipts_enabled?: boolean }>(
                        "save_owner_preferences",
                        { target_read_receipts: nextState }
                      );
                      setReceiptsEnabled(res?.read_receipts_enabled ?? nextState);
                    } catch (e) {
                      setError(e);
                    } finally {
                      setReceiptsBusy(false);
                    }
                  }}
                />
              </div>
            )}
          </section>

          {/* 4. APPS & ABOUT */}
          <h3 className="profile-label">APPS &amp; ABOUT</h3>
          <section className="card settings-group-card">
            {ctx.profile.role !== "teacher" && (
              <>
                {(ctx.owner || ctx.profile.role === "admin" || ctx.profile.is_cr) && (
                  <button
                    type="button"
                    className="settings-row"
                    onClick={() => setStorageOpen(true)}
                  >
                    <div className="setting-icon-box cyan">
                      <HardDrive size={18} />
                    </div>
                    <div className="settings-row-text">
                      <strong>Cloudflare R2 Storage</strong>
                      <small>9.9 GB border limit, breakdown &amp; failover bucket</small>
                    </div>
                    <ChevronRight size={18} className="chevron" />
                  </button>
                )}

                <InstallWebApp inSettingsRow />

                <a
                  className="settings-row external-promo"
                  href="/download/android"
                  onClick={(e) => {
                    if (isAndroidMobileDevice()) {
                      e.preventDefault();
                      openAndroidInstallPrompt();
                    }
                  }}
                  title="Download ClassMate for Android"
                >
                  <div className="setting-icon-box green">
                    <Smartphone size={18} />
                  </div>
                  <div className="settings-row-text">
                    <strong>ClassMate for Android</strong>
                    <small>Download latest native APK or install guide</small>
                  </div>
                  <ChevronRight size={18} className="chevron" />
                </a>
              </>
            )}

            <button className="settings-row mobile-hidden" onClick={() => setDeveloperOpen(true)}>
              <div className="setting-icon-box indigo">
                <Code2 size={18} />
              </div>
              <div className="settings-row-text">
                <span>About Developer</span>
                <small>Designed &amp; built by Shuaib Uddowla · MBSTU</small>
              </div>
              <ChevronRight size={18} className="chevron" />
            </button>
          </section>

          {/* SIGN OUT */}
          <div className="profile-signout-container mobile-hidden">
            <button
              type="button"
              className="profile-signout-android"
              onClick={signOut}
            >
              <LogOut size={18} />
              <span>Sign Out of ClassMate</span>
            </button>
          </div>
        </>
      )}

      <ErrorBox error={error} />

      {/* Modals */}
      {editing && (
        <Modal title="Your Profile Details" close={() => setEditing(false)}>
          <ProfileForm
            profile={ctx.profile}
            done={(p) => {
              ctx.refreshProfile(p);
              setEditing(false);
            }}
          />
        </Modal>
      )}

      {developerOpen && (
        <AboutDeveloper user={ctx.user} close={() => setDeveloperOpen(false)} />
      )}

      {storageOpen && (
        <R2StorageModal close={() => setStorageOpen(false)} />
      )}

    </div>
  );
}
