import { errorMessage } from '../lib/errors';

export function ErrorText({ error }: { error: unknown }) {
  if (!error) return null;
  return (
    <p role="alert" className="field-error">
      {errorMessage(error)}
    </p>
  );
}
