import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { authApi, getStoredToken, onUnauthorized, setStoredToken } from '../services/api';
import type { UserResponse, UserRole } from '../types/api';

interface AuthContextValue {
  user: UserResponse | null;
  token: string | null;
  loading: boolean;
  login: (usernameOrEmail: string, password: string, expectedRole?: UserRole) => Promise<UserResponse>;
  register: (username: string, email: string, password: string) => Promise<UserResponse>;
  logout: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserResponse | null>(null);
  const [token, setToken] = useState<string | null>(() => getStoredToken());
  const [loading, setLoading] = useState<boolean>(() => Boolean(getStoredToken()));

  const logout = useCallback(() => {
    setStoredToken(null);
    setToken(null);
    setUser(null);
  }, []);

  useEffect(() => {
    onUnauthorized(logout);
  }, [logout]);

  useEffect(() => {
    let active = true;
    const saved = getStoredToken();
    if (!saved) {
      setLoading(false);
      return;
    }

    authApi
      .me()
      .then((me) => {
        if (active) {
          setUser(me);
          setToken(saved);
        }
      })
      .catch(() => {
        if (active) {
          logout();
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, [logout]);

  const login = async (usernameOrEmail: string, password: string, expectedRole?: UserRole) => {
    const res = await authApi.login({ usernameOrEmail, password, expectedRole });
    setStoredToken(res.token);
    setToken(res.token);
    setUser(res.user);
    return res.user;
  };

  const register = async (username: string, email: string, password: string) => {
    const res = await authApi.register({ username, email, password });
    setStoredToken(res.token);
    setToken(res.token);
    setUser(res.user);
    return res.user;
  };

  return (
    <AuthContext.Provider value={{ user, token, loading, login, register, logout }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
