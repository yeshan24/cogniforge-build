import { useId } from 'react';
import type { InputHTMLAttributes, ReactNode } from 'react';

interface FormFieldProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'children'> {
  label: string;
  hint?: string;
  error?: string | null;
  /** Pass a <select> or <textarea> here to use it instead of the default <input>. */
  children?: (props: { id: string; 'aria-describedby'?: string; 'aria-invalid'?: boolean }) => ReactNode;
}

export default function FormField({ label, hint, error, children, id, ...inputProps }: FormFieldProps) {
  const autoId = useId();
  const fieldId = id ?? autoId;
  const messageId = error || hint ? `${fieldId}-msg` : undefined;
  const controlProps = {
    id: fieldId,
    'aria-describedby': messageId,
    'aria-invalid': error ? true : undefined,
  };

  return (
    <div className={error ? 'ui-field ui-field-invalid' : 'ui-field'}>
      <label htmlFor={fieldId}>{label}</label>
      {children ? children(controlProps) : <input {...inputProps} {...controlProps} />}
      {(error || hint) && (
        <span id={messageId} className={error ? 'ui-field-error' : 'ui-field-hint'}>
          {error || hint}
        </span>
      )}
    </div>
  );
}
