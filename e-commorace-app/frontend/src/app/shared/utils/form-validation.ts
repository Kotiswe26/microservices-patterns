import { AbstractControl, ValidationErrors } from '@angular/forms';

export function showFieldError(control: AbstractControl | null | undefined): boolean {
  return !!control && control.invalid && (control.touched || control.dirty);
}

export function fieldError(control: AbstractControl | null | undefined, label: string): string {
  if (!showFieldError(control) || !control?.errors) {
    return '';
  }

  return resolveValidationMessage(label, control.errors);
}

function resolveValidationMessage(label: string, errors: ValidationErrors): string {
  if (errors['required']) {
    return `${label} is required.`;
  }

  if (errors['email']) {
    return 'Enter a valid email address.';
  }

  if (errors['minlength']) {
    const min = errors['minlength'].requiredLength;
    return `${label} must be at least ${min} characters.`;
  }

  if (errors['maxlength']) {
    const max = errors['maxlength'].requiredLength;
    return `${label} must be at most ${max} characters.`;
  }

  if (errors['min']) {
    return `${label} must be at least ${errors['min'].min}.`;
  }

  if (errors['max']) {
    return `${label} must be at most ${errors['max'].max}.`;
  }

  if (errors['pattern']) {
    return patternMessage(label);
  }

  return `${label} is invalid.`;
}

function patternMessage(label: string): string {
  switch (label) {
    case 'Postal code':
      return 'Use 3–12 letters, numbers, spaces, or hyphens.';
    case 'Card number':
      return 'Enter exactly 16 digits with no spaces.';
    case 'Expiry (MM/YY)':
      return 'Use format MM/YY, e.g. 12/28.';
    case 'CVV':
      return 'Enter 3 or 4 digits from the back of your card.';
    default:
      return `${label} format is invalid.`;
  }
}
