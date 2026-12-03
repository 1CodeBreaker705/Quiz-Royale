import { Check, Download, Edit2, Plus, Trash2, Upload, X } from 'lucide-react';
import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import { ui } from '../components/ui';
import { ApiError, questionApi } from '../services/api';
import type {
  Category,
  CsvImportResponse,
  Difficulty,
  OptionChoice,
  QuestionRequest,
  QuestionResponse,
} from '../types/api';

const CATEGORIES: Category[] = [
  'DSA',
  'JAVA',
  'PYTHON',
  'CPP',
  'OOPS',
  'DBMS',
  'OPERATING_SYSTEMS',
  'COMPUTER_NETWORKS',
  'SYSTEM_DESIGN',
];
const CATEGORY_LABELS: Record<Category, string> = {
  DSA: 'DSA',
  JAVA: 'Java',
  PYTHON: 'Python',
  CPP: 'C++',
  OOPS: 'OOPS',
  DBMS: 'DBMS',
  OPERATING_SYSTEMS: 'Operating Systems',
  COMPUTER_NETWORKS: 'Computer Networks',
  SYSTEM_DESIGN: 'System Design',
};
const DIFFICULTIES: Difficulty[] = ['EASY', 'MEDIUM', 'HARD'];
const OPTIONS: OptionChoice[] = ['A', 'B', 'C', 'D'];

const EMPTY_FORM: QuestionRequest = {
  questionText: '',
  optionA: '',
  optionB: '',
  optionC: '',
  optionD: '',
  correctOption: 'A',
  explanation: '',
  category: 'DSA',
  difficulty: 'EASY',
};

export function AdminPage() {
  const [questions, setQuestions] = useState<QuestionResponse[]>([]);
  const [filterCategory, setFilterCategory] = useState<Category | ''>('');
  const [filterDifficulty, setFilterDifficulty] = useState<Difficulty | ''>('');
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [editingId, setEditingId] = useState<number | null>(null);
  const [modalOpen, setModalOpen] = useState(false);
  const [form, setForm] = useState<QuestionRequest>(EMPTY_FORM);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [saving, setSaving] = useState(false);

  const [csvFile, setCsvFile] = useState<File | null>(null);
  const [importing, setImporting] = useState(false);
  const [importReport, setImportReport] = useState<CsvImportResponse | null>(null);

  const loadQuestions = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const list = await questionApi.listAdmin(
        filterCategory === '' ? undefined : filterCategory,
        filterDifficulty === '' ? undefined : filterDifficulty
      );
      setQuestions(list);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to load questions');
    } finally {
      setLoading(false);
    }
  }, [filterCategory, filterDifficulty]);

  useEffect(() => {
    loadQuestions();
  }, [loadQuestions]);

  const filteredQuestions = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return questions;
    return questions.filter(
      (item) =>
        item.questionText.toLowerCase().includes(q) ||
        item.explanation.toLowerCase().includes(q) ||
        item.categoryDisplayName.toLowerCase().includes(q)
    );
  }, [questions, search]);

  const openCreateModal = () => {
    setEditingId(null);
    setForm(EMPTY_FORM);
    setFieldErrors({});
    setModalOpen(true);
  };

  const openEditModal = (q: QuestionResponse) => {
    setEditingId(q.id);
    setForm({
      questionText: q.questionText,
      optionA: q.optionA,
      optionB: q.optionB,
      optionC: q.optionC,
      optionD: q.optionD,
      correctOption: q.correctOption,
      explanation: q.explanation,
      category: q.category,
      difficulty: q.difficulty,
    });
    setFieldErrors({});
    setModalOpen(true);
  };

  const handleSave = async (e: FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setFieldErrors({});
    setError(null);
    try {
      if (editingId != null) {
        await questionApi.updateAdmin(editingId, form);
      } else {
        await questionApi.createAdmin(form);
      }
      setModalOpen(false);
      await loadQuestions();
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
        if (err.fieldErrors) setFieldErrors(err.fieldErrors);
      }
    } finally {
      setSaving(false);
    }
  };

  const handleDelete = async (id: number) => {
    if (!window.confirm('Hard delete this question? Past practice and battle snapshots stay intact.')) {
      return;
    }
    try {
      await questionApi.deleteAdmin(id);
      setQuestions((prev) => prev.filter((q) => q.id !== id));
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to delete question');
    }
  };

  const handleCsvUpload = async (e: FormEvent) => {
    e.preventDefault();
    if (!csvFile) return;
    setImporting(true);
    setError(null);
    try {
      const report = await questionApi.importCsv(csvFile);
      setImportReport(report);
      setCsvFile(null);
      await loadQuestions();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'CSV import failed');
    } finally {
      setImporting(false);
    }
  };

  const downloadTemplate = () => {
    const sample =
      'questionText,optionA,optionB,optionC,optionD,correctOption,explanation,category,difficulty\n' +
      '"What is the worst-case time complexity of QuickSort when the pivot is always an extreme element?","O(n)","O(n log n)","O(n^2)","O(log n)",C,"Choosing the smallest or largest pivot reduces each partition by only 1 element, resulting in quadratic work.",DSA,MEDIUM\n' +
      '"Which Java keyword prevents a class from being subclassed?","static","final","abstract","volatile",B,"Marking a Java class final stops inheritance cleanly at compile time.",JAVA,EASY\n' +
      '"Which Python data structure preserves insertion order and rejects duplicate keys?","list","tuple","dict","set",C,"Python dictionaries preserve key insertion order and ensure every key appears once.",PYTHON,MEDIUM\n' +
      '"What C++ keyword guarantees a null pointer literal without converting ambiguously to an integer?","NULL","void","nullptr","constexpr",C,"nullptr has its own pointer type std::nullptr_t and avoids integer overload ambiguity.",CPP,EASY\n' +
      '"Which OOP principle hides internal state behind controlled public methods?","Inheritance","Polymorphism","Encapsulation","Overloading",C,"Encapsulation bundles data and methods while restricting direct external mutation.",OOPS,EASY\n' +
      '"Which ACID property guarantees that committed database changes survive crashes?","Atomicity","Consistency","Isolation","Durability",D,"Durability ensures committed transactions stay persisted even after power loss or restart.",DBMS,MEDIUM\n' +
      '"Which CPU scheduling state applies to a process waiting on disk I/O completion?","Running","Blocked / Waiting","Ready","Terminated",B,"A process awaiting I/O cannot run on the CPU until the device interrupt marks it ready again.",OPERATING_SYSTEMS,EASY\n' +
      '"Which HTTP status code indicates a WebSocket connection upgrade succeeded?","200 OK","101 Switching Protocols","204 No Content","302 Found",B,"The server responds with 101 Switching Protocols when upgrading HTTP to full-duplex WebSocket.",COMPUTER_NETWORKS,MEDIUM\n' +
      '"Which component distributes incoming client requests evenly across multiple backend servers?","Load Balancer","Message Broker","Write-Ahead Log","Consistent Ring",A,"A load balancer sits in front of backend instances to spread traffic and handle health checks.",SYSTEM_DESIGN,HARD\n';
    const blob = new Blob([sample], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'quiz-royale-template.csv';
    link.click();
    URL.revokeObjectURL(url);
  };

  return (
    <main className={ui.page}>
      <div className={ui.pageHeader}>
        <div>
          <h1 className={ui.pageTitle}>Admin Question Bank</h1>
          <p className={ui.pageSubtitle}>Manage active questions, bulk-import CSV decks, and inspect difficulty coverage.</p>
        </div>
        <button type="button" className={`${ui.btnBase} ${ui.btnPrimary}`} onClick={openCreateModal}>
          <Plus size={15} />
          <span>Add Question</span>
        </button>
      </div>

      {error && (
        <div className={`${ui.alertBase} ${ui.badgeDanger} mb-4`}>
          <span>{error}</span>
        </div>
      )}

      <section className={`${ui.card} mb-5`}>
        <div className={ui.cardHeader}>
          <h2 className={ui.cardTitle}>
            <Upload size={17} className={ui.accentIcon} />
            Bulk CSV Import
          </h2>
          <button type="button" className={`${ui.btnBase} ${ui.btnSm} ${ui.btnSecondary}`} onClick={downloadTemplate}>
            <Download size={14} />
            <span>Download CSV Template</span>
          </button>
        </div>

        <p className="mt-0 mb-3 text-[12.5px] leading-relaxed text-[#5d5368] dark:text-[#afa4be]">
          Required columns: <span className="font-mono">questionText, optionA, optionB, optionC, optionD, correctOption, explanation, category, difficulty</span>.
          Valid <span className="font-mono">category</span> values:{' '}
          <span className="font-mono">{CATEGORIES.join(', ')}</span> ·{' '}
          <span className="font-mono">correctOption</span>: <span className="font-mono">A..D</span> ·{' '}
          <span className="font-mono">difficulty</span>: <span className="font-mono">EASY, MEDIUM, HARD</span>.
        </p>

        <form onSubmit={handleCsvUpload} className="flex flex-wrap items-center gap-3">
          <input
            type="file"
            accept=".csv,text/csv"
            onChange={(e) => setCsvFile(e.target.files?.[0] ?? null)}
            className="text-[13.5px] text-[#5d5368] file:mr-3 file:h-[34px] file:cursor-pointer file:rounded-lg file:border file:border-[#e5dced] file:bg-[#f3edf6] file:px-3 file:text-[13px] file:font-semibold file:text-[#18131d] hover:file:border-[#cfc0dc] hover:file:bg-[#f9f6fb] dark:text-[#afa4be] dark:file:border-[#2e253e] dark:file:bg-[#211b2d] dark:file:text-[#f5f2f8] dark:hover:file:border-[#43375a] dark:hover:file:bg-[#282137]"
          />
          <button
            type="submit"
            className={`${ui.btnBase} ${ui.btnSm} ${ui.btnPrimary}`}
            disabled={!csvFile || importing}
          >
            {importing ? 'Importing...' : 'Upload & Import'}
          </button>
        </form>

        {importReport && (
          <div className="mt-3.5 grid gap-2">
            <div className={`${ui.alertBase} ${ui.badgeAccent}`}>
              <span>
                Processed <strong>{importReport.totalRows}</strong> rows: <strong>{importReport.importedCount}</strong>{' '}
                imported, <strong>{importReport.duplicateCount}</strong> duplicates skipped,{' '}
                <strong>{importReport.invalidCount}</strong> invalid.
              </span>
            </div>
            {importReport.invalidRows.length > 0 && (
              <div className="text-[12.5px] text-[#b91c1c] dark:text-red-400">
                {importReport.invalidRows.map((issue) => (
                  <div key={issue.rowNumber} className="font-mono">
                    Row {issue.rowNumber}: {issue.detail}
                  </div>
                ))}
              </div>
            )}
          </div>
        )}
      </section>

      <section className={ui.card}>
        <div className="mb-4 flex flex-wrap items-center gap-3">
          <input
            className={`${ui.input} max-w-[280px]`}
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search question text..."
          />
          <select
            className={`${ui.input} max-w-[210px]`}
            value={filterCategory}
            onChange={(e) => setFilterCategory(e.target.value as Category | '')}
          >
            <option value="">All Categories</option>
            {CATEGORIES.map((c) => (
              <option key={c} value={c}>
                {CATEGORY_LABELS[c]}
              </option>
            ))}
          </select>
          <select
            className={`${ui.input} max-w-[160px]`}
            value={filterDifficulty}
            onChange={(e) => setFilterDifficulty(e.target.value as Difficulty | '')}
          >
            <option value="">All Difficulties</option>
            {DIFFICULTIES.map((d) => (
              <option key={d} value={d}>
                {d}
              </option>
            ))}
          </select>
          <span className={`${ui.badgeBase} ${ui.badgeNeutral} font-mono`}>{filteredQuestions.length} shown</span>
        </div>

        {loading ? (
          <p className="text-[#5d5368] dark:text-[#afa4be]">Loading question bank...</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full border-collapse text-[13.5px]">
              <thead>
                <tr className="border-b border-[#e5dced] text-left text-[11.5px] font-bold tracking-[0.04em] text-[#877a94] uppercase dark:border-[#2e253e] dark:text-[#7c708e]">
                  <th className="px-2.5 py-2.5">ID</th>
                  <th className="px-2.5 py-2.5">Subject</th>
                  <th className="px-2.5 py-2.5">Level</th>
                  <th className="px-2.5 py-2.5">Question</th>
                  <th className="px-2.5 py-2.5">Answer</th>
                  <th className="px-2.5 py-2.5 text-right">Actions</th>
                </tr>
              </thead>
              <tbody>
                {filteredQuestions.map((q) => (
                  <tr key={q.id} className="border-b border-[#e5dced] last:border-b-0 dark:border-[#2e253e]">
                    <td className="px-2.5 py-3 font-mono">#{q.id}</td>
                    <td className="px-2.5 py-3">
                      <span className={`${ui.badgeBase} ${ui.badgeNeutral}`}>{q.categoryDisplayName}</span>
                    </td>
                    <td className="px-2.5 py-3">
                      <span
                        className={`${ui.badgeBase} ${
                          q.difficulty === 'EASY'
                            ? ui.badgeSuccess
                            : q.difficulty === 'MEDIUM'
                              ? ui.badgeWarn
                              : ui.badgeDanger
                        }`}
                      >
                        {q.difficulty}
                      </span>
                    </td>
                    <td className="max-w-[480px] px-2.5 py-3">
                      <div className="font-semibold">{q.questionText}</div>
                      <div className="mt-0.5 text-xs text-[#5d5368] dark:text-[#afa4be]">{q.explanation}</div>
                    </td>
                    <td className="px-2.5 py-3">
                      <span className={`${ui.badgeBase} ${ui.badgeAccent} font-mono`}>{q.correctOption}</span>
                    </td>
                    <td className="px-2.5 py-3 text-right whitespace-nowrap">
                      <button
                        type="button"
                        className={`${ui.btnIcon} mr-1.5`}
                        onClick={() => openEditModal(q)}
                        title="Edit question"
                      >
                        <Edit2 size={14} />
                      </button>
                      <button
                        type="button"
                        className={`${ui.btnIcon} text-[#b91c1c] dark:text-red-400`}
                        onClick={() => handleDelete(q.id)}
                        title="Delete question"
                      >
                        <Trash2 size={14} />
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {modalOpen && (
        <div
          className="fixed inset-0 z-50 grid place-items-center bg-[#0d1016]/60 p-5"
          role="dialog"
          aria-modal="true"
        >
          <div className="max-h-[90vh] w-full max-w-[640px] overflow-y-auto rounded-[14px] border border-[#e5dced] bg-white p-6 shadow-xl dark:border-[#2e253e] dark:bg-[#171320]">
            <div className={ui.cardHeader}>
              <h2 className={ui.cardTitle}>{editingId != null ? `Edit Question #${editingId}` : 'New Question'}</h2>
              <button type="button" className={ui.btnIcon} onClick={() => setModalOpen(false)}>
                <X size={16} />
              </button>
            </div>

            <form onSubmit={handleSave} className="grid gap-3">
              <label className="flex flex-col gap-1.5">
                <span className={ui.label}>Question Text</span>
                <textarea
                  className={ui.input}
                  rows={2}
                  value={form.questionText}
                  onChange={(e) => setForm({ ...form, questionText: e.target.value })}
                  required
                />
                {fieldErrors.questionText && (
                  <span className="text-xs text-[#b91c1c] dark:text-red-400">{fieldErrors.questionText}</span>
                )}
              </label>

              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                {OPTIONS.map((opt) => {
                  const key = `option${opt}` as keyof QuestionRequest;
                  return (
                    <label key={opt} className="flex flex-col gap-1.5">
                      <span className={ui.label}>Option {opt}</span>
                      <input
                        className={ui.input}
                        value={form[key] as string}
                        onChange={(e) => setForm({ ...form, [key]: e.target.value })}
                        required
                      />
                    </label>
                  );
                })}
              </div>

              <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
                <label className="flex flex-col gap-1.5">
                  <span className={ui.label}>Correct Option</span>
                  <select
                    className={ui.input}
                    value={form.correctOption}
                    onChange={(e) => setForm({ ...form, correctOption: e.target.value as OptionChoice })}
                  >
                    {OPTIONS.map((opt) => (
                      <option key={opt} value={opt}>
                        Option {opt}
                      </option>
                    ))}
                  </select>
                </label>

                <label className="flex flex-col gap-1.5">
                  <span className={ui.label}>Subject</span>
                  <select
                    className={ui.input}
                    value={form.category}
                    onChange={(e) => setForm({ ...form, category: e.target.value as Category })}
                  >
                    {CATEGORIES.map((c) => (
                      <option key={c} value={c}>
                        {CATEGORY_LABELS[c]}
                      </option>
                    ))}
                  </select>
                </label>

                <label className="flex flex-col gap-1.5">
                  <span className={ui.label}>Difficulty</span>
                  <select
                    className={ui.input}
                    value={form.difficulty}
                    onChange={(e) => setForm({ ...form, difficulty: e.target.value as Difficulty })}
                  >
                    {DIFFICULTIES.map((d) => (
                      <option key={d} value={d}>
                        {d}
                      </option>
                    ))}
                  </select>
                </label>
              </div>

              <label className="flex flex-col gap-1.5">
                <span className={ui.label}>Explanation</span>
                <textarea
                  className={ui.input}
                  rows={2}
                  value={form.explanation}
                  onChange={(e) => setForm({ ...form, explanation: e.target.value })}
                  required
                />
              </label>

              <div className="mt-2 flex justify-end gap-2.5">
                <button type="button" className={`${ui.btnBase} ${ui.btnSecondary}`} onClick={() => setModalOpen(false)}>
                  Cancel
                </button>
                <button type="submit" className={`${ui.btnBase} ${ui.btnPrimary}`} disabled={saving}>
                  <Check size={15} />
                  <span>{saving ? 'Saving...' : 'Save Question'}</span>
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </main>
  );
}
