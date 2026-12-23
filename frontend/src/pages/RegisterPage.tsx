import { useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ArrowRight } from 'lucide-react';
import { toast } from 'sonner';
import { AuthSplitLayout } from '@/components/layout/AuthSplitLayout';
import { Button, Card, CardContent, CardDescription, CardHeader, CardTitle, ErrorBanner, Input } from '@/components/ui';
import { getDefaultRouteForRole, useAuth } from '@/context/AuthContext';
import { ApiError } from '@/lib/api';

export function RegisterPage() {
  const { register } = useAuth();
  const navigate = useNavigate();

  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [password, setPassword] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const clearFieldError = (field: string) => {
    if (fieldErrors[field]) {
      setFieldErrors((prev) => ({ ...prev, [field]: '' }));
    }
  };

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSubmitError(null);

    const localErrors: Record<string, string> = {};
    const trimmedName = fullName.trim();
    const trimmedEmail = email.trim();
    const trimmedPhone = phone.trim();

    if (!trimmedName) {
      localErrors.fullName = 'Please enter your full name.';
    }
    if (!trimmedEmail) {
      localErrors.email = 'Please enter your email address.';
    } else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmedEmail)) {
      localErrors.email = 'Please enter a valid email address.';
    }
    if (!trimmedPhone) {
      localErrors.phone = 'Please enter your mobile number.';
    }
    if (!password) {
      localErrors.password = 'Please create a password.';
    } else if (password.length < 6) {
      localErrors.password = 'Password must be at least 6 characters.';
    }

    if (Object.keys(localErrors).length > 0) {
      setFieldErrors(localErrors);
      return;
    }

    setFieldErrors({});
    setIsSubmitting(true);

    try {
      const auth = await register({
        fullName: trimmedName,
        email: trimmedEmail,
        phone: trimmedPhone,
        password,
      });
      toast.success('Your PayLink account is ready');
      navigate(getDefaultRouteForRole(auth.role), { replace: true });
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
            Create your account
          </CardTitle>
          <CardDescription className="text-[13px]">
            Open a personal PayLink wallet for instant bill payments and top-ups.
          </CardDescription>
        </CardHeader>

        <CardContent className="px-7 pb-7 pt-4">
          <form onSubmit={handleSubmit} noValidate className="space-y-4">
            {submitError !== null && <ErrorBanner error={submitError} />}

            <Input
              label="Full name"
              type="text"
              name="fullName"
              autoComplete="name"
              placeholder="Ahmed Mohamed"
              value={fullName}
              onChange={(e) => {
                setFullName(e.target.value);
                clearFieldError('fullName');
              }}
              error={fieldErrors.fullName}
            />

            <Input
              label="Email address"
              type="email"
              name="email"
              autoComplete="email"
              placeholder="name@example.com"
              value={email}
              onChange={(e) => {
                setEmail(e.target.value);
                clearFieldError('email');
              }}
              error={fieldErrors.email}
            />

            <Input
              label="Mobile number"
              type="tel"
              name="phone"
              autoComplete="tel"
              placeholder="01012345678"
              value={phone}
              onChange={(e) => {
                setPhone(e.target.value);
                clearFieldError('phone');
              }}
              error={fieldErrors.phone}
            />

            <Input
              label="Password"
              type="password"
              name="password"
              autoComplete="new-password"
              placeholder="Create a secure password"
              helperText="Must be at least 6 characters."
              value={password}
              onChange={(e) => {
                setPassword(e.target.value);
                clearFieldError('password');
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
                Create account
              </Button>
            </div>
          </form>

          <p className="mt-6 text-center text-[13px] text-[var(--color-ink-secondary)]">
            Already have an account?{' '}
            <Link
              to="/login"
              className="font-medium text-[var(--color-brand-accent)] hover:text-[var(--color-brand-accent-hover)] transition-colors"
            >
              Sign in
            </Link>
          </p>
        </CardContent>
      </Card>
    </AuthSplitLayout>
  );
}
