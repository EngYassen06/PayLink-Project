import { useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { ArrowRight } from 'lucide-react';
import { toast } from 'sonner';
import { AuthSplitLayout } from '@/components/layout/AuthSplitLayout';
import { Button, Card, CardContent, CardDescription, CardHeader, CardTitle, ErrorBanner, Input } from '@/components/ui';
import { getDefaultRouteForRole, useAuth } from '@/context/AuthContext';
import { ApiError } from '@/lib/api';

interface LocationState {
  from?: { pathname?: string };
}

export function LoginPage() {
  const { login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const state = location.state as LocationState | null;

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSubmitError(null);

    const localErrors: Record<string, string> = {};
    const trimmedEmail = email.trim();
    if (!trimmedEmail) {
      localErrors.email = 'Please enter your email address.';
    } else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmedEmail)) {
      localErrors.email = 'Please enter a valid email address.';
    }
    if (!password) {
      localErrors.password = 'Please enter your password.';
    }

    if (Object.keys(localErrors).length > 0) {
      setFieldErrors(localErrors);
      return;
    }

    setFieldErrors({});
    setIsSubmitting(true);

    try {
      const auth = await login({ email: trimmedEmail, password });
      toast.success(`Welcome back, ${auth.fullName}`);
      const target = state?.from?.pathname || getDefaultRouteForRole(auth.role);
      navigate(target, { replace: true });
    } catch (err) {
      if (err instanceof ApiError && err.validationErrors) {
        setFieldErrors(err.validationErrors);
      } else {
        setSubmitError(err);
      }
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <AuthSplitLayout>
      <Card elevated>
        <CardHeader className="px-7 pt-7 pb-2">
          <CardTitle className="text-xl font-semibold tracking-[-0.02em]">
            Sign in to PayLink
          </CardTitle>
          <CardDescription className="text-[13px]">
            Enter your credentials to access your PayLink workspace.
          </CardDescription>
        </CardHeader>

        <CardContent className="px-7 pb-7 pt-4">
          <form onSubmit={handleSubmit} noValidate className="space-y-4">
            {submitError !== null && <ErrorBanner error={submitError} />}

            <Input
              label="Email address"
              type="email"
              name="email"
              autoComplete="email"
              placeholder="name@example.com"
              value={email}
              onChange={(e) => {
                setEmail(e.target.value);
                if (fieldErrors.email) {
                  setFieldErrors((prev) => ({ ...prev, email: '' }));
                }
              }}
              error={fieldErrors.email}
            />

            <Input
              label="Password"
              type="password"
              name="password"
              autoComplete="current-password"
              placeholder="Enter your password"
              value={password}
              onChange={(e) => {
                setPassword(e.target.value);
                if (fieldErrors.password) {
                  setFieldErrors((prev) => ({ ...prev, password: '' }));
                }
              }}
              error={fieldErrors.password}
            />

            <div className="pt-1">
              <Button
                type="submit"
                variant="primary"
                size="lg"
                fullWidth
                loading={isSubmitting}
                rightIcon={<ArrowRight className="h-4 w-4" />}
              >
                Sign in
              </Button>
            </div>
          </form>

          <p className="mt-6 text-center text-[13px] text-[var(--color-ink-secondary)]">
            New to PayLink?{' '}
            <Link
              to="/register"
              className="font-medium text-[var(--color-brand-accent)] hover:text-[var(--color-brand-accent-hover)] transition-colors"
            >
              Create an account
            </Link>
          </p>
        </CardContent>
      </Card>
    </AuthSplitLayout>
  );
}
