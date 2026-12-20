import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import { useQueryClient } from '@tanstack/react-query';
import type {
  AuthResponse,
  LoginRequest,
  RegisterRequest,
  UserRole,
} from '@/types/api';
import {
  authApi,
  clearStoredAuth,
  getStoredAuth,
  setStoredAuth,
  subscribeUnauthorized,
} from '@/lib/api';

export function getDefaultRouteForRole(role: UserRole): string {
  switch (role) {
    case 'CUSTOMER':
    case 'AGENT':
      return '/dashboard';
    case 'SUPPORT':
      return '/support/payments';
    case 'ADMIN':
      return '/admin/billers';
  }
}

interface AuthContextValue {
  user: AuthResponse | null;
  isAuthenticated: boolean;
  login: (payload: LoginRequest) => Promise<AuthResponse>;
  register: (payload: RegisterRequest) => Promise<AuthResponse>;
  logout: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient();
  const [user, setUser] = useState<AuthResponse | null>(() => getStoredAuth());

  useEffect(() => {
    return subscribeUnauthorized(() => {
      setUser(null);
      queryClient.clear();
    });
  }, [queryClient]);

  const login = useCallback(async (payload: LoginRequest): Promise<AuthResponse> => {
    const auth = await authApi.login(payload);
    setStoredAuth(auth);
    setUser(auth);
    return auth;
  }, []);

  const register = useCallback(async (payload: RegisterRequest): Promise<AuthResponse> => {
    const auth = await authApi.register(payload);
    setStoredAuth(auth);
    setUser(auth);
    return auth;
  }, []);

  const logout = useCallback(() => {
    clearStoredAuth();
    setUser(null);
    queryClient.clear();
  }, [queryClient]);

  const value = useMemo<AuthContextValue>(
    () => ({
      user,
      isAuthenticated: user !== null,
      login,
      register,
      logout,
    }),
    [user, login, register, logout],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return ctx;
}
