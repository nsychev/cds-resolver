import { Component, type ErrorInfo, type ReactNode } from 'react';

interface Props {
  children: ReactNode
}

interface State {
  error: Error | null
}

export class Guard extends Component<Props, State> {
  state: State = { error: null };

  static getDerivedStateFromError(error: Error): State {
    return { error };
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error('The screen stopped drawing', error, info.componentStack);
  }

  render() {
    const { error } = this.state;
    if (!error) return this.props.children;

    return (
      <div className="guard">
        <div className="guard__title">We’ll be back soon</div>
        <div className="guard__detail">{error.message}</div>
        <div className="guard__hint">Try reloading the page.</div>
      </div>
    );
  }
}
