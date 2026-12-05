import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ApiError, saveBlob } from '../../api/client';
import { formatDate } from '../../api/actions';
import {
  ACCEPT,
  EVIDENCE_STATUS_LABELS,
  EVIDENCE_STATUS_TONES,
  EVIDENCE_TYPE_LABELS,
  evidenceApi,
  fileMeta,
  fileProblem,
  shortName,
} from '../../api/evidence';
import type { EvidenceDecision, EvidenceDetail } from '../../api/evidence';
import { daysUntil } from '../../api/policies';
import { useAuth } from '../../auth/AuthContext';
import { canReviewEvidence, canWriteEvidence } from '../../auth/roles';
import Button from '../../components/Button';
import { CheckIcon, ClockIcon, CloseIcon, DownloadIcon, FileIcon, UploadIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import BackLink from '../controls/BackLink';

interface Loaded {
  id: number;
  evidence: EvidenceDetail | null;
  error: string | null;
}

interface HistoryItem {
  label: string;
  meta: string;
  tone: 'primary' | 'dark' | 'faint' | 'success' | 'danger';
}

function history(e: EvidenceDetail): HistoryItem[] {
  const by = shortName(e.submittedBy);
  const items: HistoryItem[] = [];
  if (e.reviewedAt && e.reviewStatus !== 'SUBMITTED') {
    const approved = e.reviewStatus === 'APPROVED';
    items.push({
      label: `${approved ? 'Approved' : 'Rejected'}${e.reviewComment ? `: “${e.reviewComment}”` : ''}`,
      meta: `${e.reviewer ? shortName(e.reviewer) : 'Reviewer'} · ${formatDate(e.reviewedAt)}`,
      tone: approved ? 'success' : 'danger',
    });
  }
  items.push({ label: 'Submitted for review', meta: `${by} · ${formatDate(e.submittedAt)}`, tone: 'primary' });
  items.push({
    label: `Linked to ${e.controlCode}${e.policyTitle ? ` and ${e.policyTitle}` : ''}`,
    meta: `${by} · ${formatDate(e.submittedAt)}`,
    tone: 'dark',
  });
  if (e.fileUploadedAt) {
    items.push({ label: `File uploaded: ${e.fileName}`, meta: formatDate(e.fileUploadedAt), tone: 'faint' });
  }
  return items;
}

export default function EvidenceDetailPage() {
  const { id: idParam } = useParams();
  const id = Number(idParam);
  const { role } = useAuth();
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const [comment, setComment] = useState('');
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const replaceInput = useRef<HTMLInputElement>(null);

  const load = useCallback(
    () =>
      evidenceApi
        .get(id)
        .then((evidence) => setLoaded({ id, evidence, error: null }))
        .catch((err: unknown) =>
          setLoaded({ id, evidence: null, error: err instanceof ApiError ? err.message : 'Could not load evidence.' }),
        ),
    [id],
  );

  useEffect(() => {
    void load();
  }, [load]);

  async function run(action: () => Promise<unknown>, fallback: string) {
    setBusy(true);
    setActionError(null);
    try {
      await action();
      await load();
    } catch (err) {
      setActionError(err instanceof ApiError ? err.message : fallback);
    } finally {
      setBusy(false);
    }
  }

  const review = (decision: EvidenceDecision) =>
    run(async () => {
      await evidenceApi.review(id, decision, comment.trim() || null);
      setComment('');
    }, 'Could not save the review.');

  function replace(file: File | undefined) {
    if (!file) return;
    const problem = fileProblem(file);
    if (problem) {
      setActionError(problem);
      return;
    }
    void run(() => evidenceApi.uploadFile(id, file), 'Could not upload the file.');
  }

  async function download(e: EvidenceDetail) {
    setActionError(null);
    try {
      saveBlob(await evidenceApi.downloadFile(e.id), e.fileName ?? 'evidence');
    } catch (err) {
      setActionError(err instanceof ApiError ? err.message : 'Could not download the file.');
    }
  }

  const back = <BackLink to="/evidence" label="Back to Evidence" />;
  const current = loaded?.id === id ? loaded : null;
  if (!current) return <p className="muted">Loading evidence...</p>;
  if (current.error || !current.evidence) {
    return (
      <>
        {back}
        <div className="error" role="alert">
          {current.error ?? 'Evidence not found.'}
        </div>
      </>
    );
  }

  const e = current.evidence;
  const writer = canWriteEvidence(role);
  const reviewer = canReviewEvidence(role);
  const pending = e.reviewStatus === 'SUBMITTED';
  const daysLeft = e.status === 'EXPIRING' || e.status === 'EXPIRED' ? daysUntil(e.validUntil) : null;
  const expiryClass = e.status === 'EXPIRED' ? 'pol-expiry-expired' : e.status === 'EXPIRING' ? 'pol-expiry-soon' : undefined;
  const subtitle = [
    EVIDENCE_TYPE_LABELS[e.evidenceType] ?? e.evidenceType,
    e.fileName ? fileMeta(e) : null,
    `uploaded by ${shortName(e.submittedBy)} on ${formatDate(e.submittedAt)}`,
  ]
    .filter(Boolean)
    .join(' · ');

  return (
    <>
      {back}
      <PageHeader
        title={e.title}
        subtitle={subtitle}
        actions={
          <>
            {e.fileName && (
              <Button variant="outline" icon={<DownloadIcon size={16} />} onClick={() => void download(e)} disabled={busy}>
                Download
              </Button>
            )}
            {writer && (
              <>
                <Button variant="outline" icon={<UploadIcon size={16} />} onClick={() => replaceInput.current?.click()} disabled={busy}>
                  {e.fileName ? 'Replace file' : 'Upload file'}
                </Button>
                <input
                  ref={replaceInput}
                  type="file"
                  accept={ACCEPT}
                  hidden
                  aria-label="Replacement file"
                  onChange={(ev) => {
                    replace(ev.target.files?.[0]);
                    ev.target.value = '';
                  }}
                />
              </>
            )}
          </>
        }
      />

      {actionError && (
        <div className="error" role="alert">
          {actionError}
        </div>
      )}

      <div className="ctl-detail evd-detail">
        <div className="ctl-detail-main">
          <section className="ui-card evd-preview">
            <div className="evd-preview-name">
              <FileIcon size={18} />
              {e.fileName ?? 'No file attached yet'}
            </div>
            {e.fileName ? (
              <div className="evd-preview-lines" aria-hidden="true">
                {Array.from({ length: 10 }, (_, i) => (
                  <span key={i} />
                ))}
              </div>
            ) : (
              <p className="ctl-links-empty">
                {writer ? 'Use “Upload file” to attach the evidence.' : 'The submitter has not attached a file yet.'}
              </p>
            )}
            {e.notes && (
              <div className="evd-notes">
                <span className="pol-panel-heading">Notes for the reviewer</span>
                <p className="ctl-description">{e.notes}</p>
              </div>
            )}
          </section>

          <section className="ui-card">
            <h2 className="ctl-card-title evd-card-title">Evidence history</h2>
            <ol className="evd-history">
              {history(e).map((item) => (
                <li key={item.label} className={`evd-history-${item.tone}`}>
                  <strong>{item.label}</strong>
                  <span>{item.meta}</span>
                </li>
              ))}
            </ol>
          </section>
        </div>

        <div className="ctl-detail-side">
          <section className="ui-card">
            <h2 className="ctl-card-title evd-card-title">Details</h2>
            <dl className="ctl-facts">
              <div>
                <dt>Status</dt>
                <dd>
                  <StatusBadge tone={EVIDENCE_STATUS_TONES[e.status]}>{EVIDENCE_STATUS_LABELS[e.status]}</StatusBadge>
                </dd>
              </div>
              <div>
                <dt>Control</dt>
                <dd>
                  <Link to={`/controls/${e.controlId}`} className="pol-tag pol-tag-active" title={e.controlName}>
                    {e.controlCode}
                  </Link>
                </dd>
              </div>
              <div>
                <dt>Policy</dt>
                <dd>{e.policyId ? <Link to={`/policies/${e.policyId}`} className="evd-plain-link">{e.policyTitle}</Link> : '—'}</dd>
              </div>
              <div>
                <dt>Collected</dt>
                <dd>{formatDate(e.collectedOn)}</dd>
              </div>
              <div>
                <dt>Valid until</dt>
                <dd className={expiryClass}>{formatDate(e.validUntil)}</dd>
              </div>
            </dl>
          </section>

          {daysLeft !== null && (
            <div className={daysLeft < 0 ? 'pol-alert pol-alert-danger' : 'pol-alert'} role="status">
              <ClockIcon size={16} />
              {daysLeft < 0
                ? `Expired ${-daysLeft} day${daysLeft === -1 ? '' : 's'} ago. Upload new evidence to keep the control supported.`
                : `Expires in ${daysLeft} day${daysLeft === 1 ? '' : 's'}. Collect new evidence before then.`}
            </div>
          )}

          {reviewer && pending && (
            <section className="ui-card">
              <h2 className="ctl-card-title evd-card-title">Review decision</h2>
              {e.mine ? (
                <p className="evd-workflow-note">You submitted this evidence, so another reviewer must decide on it.</p>
              ) : (
                <>
                  <textarea
                    className="pol-comment"
                    rows={3}
                    maxLength={255}
                    placeholder="Add a review comment..."
                    aria-label="Review comment"
                    value={comment}
                    onChange={(ev) => setComment(ev.target.value)}
                  />
                  <div className="pol-review-actions">
                    <Button icon={<CheckIcon size={16} />} onClick={() => void review('APPROVED')} disabled={busy}>
                      Approve
                    </Button>
                    <Button variant="outline" icon={<CloseIcon size={16} />} onClick={() => void review('REJECTED')} disabled={busy}>
                      Reject
                    </Button>
                  </div>
                </>
              )}
            </section>
          )}
        </div>
      </div>
    </>
  );
}
