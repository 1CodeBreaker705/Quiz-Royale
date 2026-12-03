import type {
  ApiErrorBody,
  AuthResponse,
  BattleRoomStateResponse,
  Category,
  CategoryStatsResponse,
  CategorySummaryResponse,
  CsvImportResponse,
  Difficulty,
  OptionChoice,
  PracticeAnswerFeedbackResponse,
  PracticeMode,
  PracticeSessionResponse,
  QuestionRequest,
  QuestionResponse,
  UserResponse,
  UserRole,
} from '../types/api';

const TOKEN_STORAGE_KEY = 'qr_jwt_token';
const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/+$/, '');

export class ApiError extends Error {
  status: number;
  fieldErrors?: Record<string, string>;

  constructor(status: number, message: string, fieldErrors?: Record<string, string>) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.fieldErrors = fieldErrors;
  }
}

export function getStoredToken(): string | null {
  return localStorage.getItem(TOKEN_STORAGE_KEY);
}

export function setStoredToken(token: string | null) {
  if (token) {
    localStorage.setItem(TOKEN_STORAGE_KEY, token);
  } else {
    localStorage.removeItem(TOKEN_STORAGE_KEY);
  }
}

let unauthorizedListener: (() => void) | null = null;
export function onUnauthorized(listener: () => void) {
  unauthorizedListener = listener;
}

async function apiFetch<T>(path: string, options: RequestInit = {}): Promise<T> {
  const token = getStoredToken();
  const headers = new Headers(options.headers);

  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }
  if (!(options.body instanceof FormData) && options.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  const response = await fetch(`${API_BASE_URL}${path}`, { ...options, headers });

  if (!response.ok) {
    let parsed: ApiErrorBody | null = null;
    try {
      parsed = (await response.json()) as ApiErrorBody;
    } catch {
      // fallback below
    }

    if (response.status === 401 && unauthorizedListener && !path.startsWith('/api/auth/')) {
      unauthorizedListener();
    }

    const message = parsed?.message || `Request failed with status ${response.status}`;
    throw new ApiError(response.status, message, parsed?.errors);
  }

  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

export const authApi = {
  health: () => apiFetch<{ status: string }>('/api/auth/health'),
  register: (payload: { username: string; email: string; password: string }) =>
    apiFetch<AuthResponse>('/api/auth/register', { method: 'POST', body: JSON.stringify(payload) }),
  login: (payload: { usernameOrEmail: string; password: string; expectedRole?: UserRole }) =>
    apiFetch<AuthResponse>('/api/auth/login', { method: 'POST', body: JSON.stringify(payload) }),
  logout: () => apiFetch<void>('/api/auth/logout', { method: 'POST' }),
  me: () => apiFetch<UserResponse>('/api/users/me'),
};

export const questionApi = {
  getCategories: () => apiFetch<CategorySummaryResponse[]>('/api/questions/categories'),
  listAdmin: (category?: Category, difficulty?: Difficulty) => {
    const params = new URLSearchParams();
    if (category) params.set('category', category);
    if (difficulty) params.set('difficulty', difficulty);
    const qs = params.toString();
    return apiFetch<QuestionResponse[]>(`/api/admin/questions${qs ? `?${qs}` : ''}`);
  },
  createAdmin: (payload: QuestionRequest) =>
    apiFetch<QuestionResponse>('/api/admin/questions', { method: 'POST', body: JSON.stringify(payload) }),
  updateAdmin: (id: number, payload: QuestionRequest) =>
    apiFetch<QuestionResponse>(`/api/admin/questions/${id}`, { method: 'PUT', body: JSON.stringify(payload) }),
  deleteAdmin: (id: number) => apiFetch<void>(`/api/admin/questions/${id}`, { method: 'DELETE' }),
  importCsv: (file: File) => {
    const form = new FormData();
    form.append('file', file);
    return apiFetch<CsvImportResponse>('/api/admin/questions/import', { method: 'POST', body: form });
  },
};

export const practiceApi = {
  start: (payload: {
    category: Category | null;
    difficulty: Difficulty | null;
    questionCount: number;
    mode: PracticeMode;
    durationSeconds: number | null;
    excludeQuestionIds?: number[];
  }) => apiFetch<PracticeSessionResponse>('/api/practice/start', { method: 'POST', body: JSON.stringify(payload) }),
  getSession: (sessionId: number) => apiFetch<PracticeSessionResponse>(`/api/practice/${sessionId}`),
  submitAnswer: (sessionId: number, selectedOption: OptionChoice) =>
    apiFetch<PracticeAnswerFeedbackResponse>(`/api/practice/${sessionId}/answer`, {
      method: 'POST',
      body: JSON.stringify({ selectedOption }),
    }),
  nextQuestion: (sessionId: number, selectedOption?: OptionChoice) =>
    apiFetch<PracticeSessionResponse>(`/api/practice/${sessionId}/next`, {
      method: 'POST',
      body: selectedOption ? JSON.stringify({ selectedOption }) : undefined,
    }),
  getStats: () => apiFetch<CategoryStatsResponse[]>('/api/practice/stats'),
};

export const battleApi = {
  listRooms: () => apiFetch<BattleRoomStateResponse[]>('/api/battle/rooms'),
  createRoom: (payload: {
    category: Category | null;
    difficulty: Difficulty | null;
    questionCount: number;
    durationSeconds: number;
    maxPlayers: number;
  }) => apiFetch<BattleRoomStateResponse>('/api/battle/rooms', { method: 'POST', body: JSON.stringify(payload) }),
  getRoom: (roomCode: string) => apiFetch<BattleRoomStateResponse>(`/api/battle/rooms/${roomCode}`),
  joinRoom: (roomCode: string) =>
    apiFetch<BattleRoomStateResponse>(`/api/battle/rooms/${roomCode}/join`, { method: 'POST' }),
  leaveRoom: (roomCode: string) =>
    apiFetch<void>(`/api/battle/rooms/${roomCode}/leave`, { method: 'POST' }),
  toggleReady: (roomCode: string, ready: boolean) =>
    apiFetch<BattleRoomStateResponse>(`/api/battle/rooms/${roomCode}/ready`, {
      method: 'POST',
      body: JSON.stringify({ ready }),
    }),
  startMatch: (roomCode: string, excludeQuestionIds?: number[]) =>
    apiFetch<BattleRoomStateResponse>(`/api/battle/rooms/${roomCode}/start`, {
      method: 'POST',
      body: excludeQuestionIds?.length ? JSON.stringify({ excludeQuestionIds }) : undefined,
    }),
  nextQuestion: (roomCode: string, selectedOption?: OptionChoice) =>
    apiFetch<BattleRoomStateResponse>(`/api/battle/rooms/${roomCode}/next`, {
      method: 'POST',
      body: selectedOption ? JSON.stringify({ selectedOption }) : undefined,
    }),
  cancelRoom: (roomCode: string) =>
    apiFetch<BattleRoomStateResponse>(`/api/battle/rooms/${roomCode}/cancel`, { method: 'POST' }),
};
