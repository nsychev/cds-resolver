import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { basePath } from './base';
import { Session } from './pages/Session';

export default function App() {
  return (
    <BrowserRouter basename={basePath || '/'}>
      <Routes>
        <Route path="/host" element={<Session role="host" />} />
        <Route path="*" element={<Session role="view" />} />
      </Routes>
    </BrowserRouter>
  );
}
