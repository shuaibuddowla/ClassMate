"use client";

import { useEffect, useState } from "react";
import {
  Archive as ArchiveIcon,
  ArrowRight,
  FolderOpen,
  HelpCircle,
  Sparkles,
  Upload,
  X,
} from "lucide-react";

const SEEN_PREFIX = "classmate:feature-seen:";
const ACTIVE_FEATURE_ID = "department-archive-v1";

export function hasSeenFeature(featureId = ACTIVE_FEATURE_ID): boolean {
  try {
    return localStorage.getItem(`${SEEN_PREFIX}${featureId}`) === "1";
  } catch {
    return true;
  }
}

export function markFeatureSeen(featureId = ACTIVE_FEATURE_ID) {
  try {
    localStorage.setItem(`${SEEN_PREFIX}${featureId}`, "1");
  } catch {
    // ignore storage errors
  }
}

/**
 * Reusable "What's New" feature announcement popup.
 * Shows once per user after a new feature ships, and triggers an animated
 * spotlight pulse on the target navigation tab until the user visits it.
 */
export function FeatureSpotlight({
  deptCode,
  enabled,
  onExplore,
  onHighlightTab,
}: {
  deptCode: string;
  enabled: boolean;
  onExplore: () => void;
  onHighlightTab: (active: boolean) => void;
}) {
  const [open, setOpen] = useState(false);

  useEffect(() => {
    if (!enabled) {
      onHighlightTab(false);
      return;
    }
    const seen = hasSeenFeature(ACTIVE_FEATURE_ID);
    if (!seen) {
      onHighlightTab(true);
      const timer = window.setTimeout(() => setOpen(true), 650);
      return () => window.clearTimeout(timer);
    }
  }, [enabled, onHighlightTab]);

  if (!enabled || !open) return null;

  const label = `${deptCode || "CSE"} Archive`;

  const dismiss = () => {
    markFeatureSeen(ACTIVE_FEATURE_ID);
    setOpen(false);
  };

  const explore = () => {
    markFeatureSeen(ACTIVE_FEATURE_ID);
    setOpen(false);
    onExplore();
  };

  return (
    <div
      className="cm-spotlight-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label={`New feature: ${label}`}
      onClick={dismiss}
    >
      <div className="cm-spotlight-card" onClick={(e) => e.stopPropagation()}>
        <button
          type="button"
          className="cm-spotlight-close"
          aria-label="Close announcement"
          onClick={dismiss}
        >
          <X size={18} />
        </button>

        <div className="cm-spotlight-hero">
          <div className="cm-spotlight-icon-ring">
            <div className="cm-spotlight-icon-box">
              <ArchiveIcon size={28} strokeWidth={2.1} />
            </div>
          </div>
          <span className="cm-spotlight-badge">
            <Sparkles size={12} /> NEW FEATURE
          </span>
          <h2>Introducing {label}</h2>
          <p>
            One shared place for study materials, past semesters, and Question
            Banks across every batch in your department.
          </p>
        </div>

        <div className="cm-spotlight-features">
          <div className="cm-spotlight-feature-row">
            <span className="cm-spotlight-feat-icon blue">
              <FolderOpen size={17} />
            </span>
            <div>
              <strong>Browse by Batch &amp; Semester</strong>
              <small>Access real-time and completed semester files cleanly.</small>
            </div>
          </div>

          <div className="cm-spotlight-feature-row">
            <span className="cm-spotlight-feat-icon violet">
              <HelpCircle size={17} />
            </span>
            <div>
              <strong>Dedicated Question Bank</strong>
              <small>Find Class Test (CT) and Semester Final papers by year.</small>
            </div>
          </div>

          <div className="cm-spotlight-feature-row">
            <span className="cm-spotlight-feat-icon emerald">
              <Upload size={17} />
            </span>
            <div>
              <strong>Everyone Can Contribute</strong>
              <small>Upload notes or missing past-semester papers anytime.</small>
            </div>
          </div>
        </div>

        <div className="cm-spotlight-actions">
          <button
            type="button"
            className="cm-spotlight-primary-btn"
            onClick={explore}
          >
            <span>Open {label}</span>
            <ArrowRight size={16} />
          </button>
          <button
            type="button"
            className="cm-spotlight-secondary-btn"
            onClick={dismiss}
          >
            Got it
          </button>
        </div>
      </div>
    </div>
  );
}
