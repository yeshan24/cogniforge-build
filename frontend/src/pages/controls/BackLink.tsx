import { Link } from 'react-router-dom';
import { ArrowLeftIcon } from '../../components/Icons';

export default function BackLink({ to = '/controls', label = 'Back to Control Library' }) {
  return (
    <Link to={to} className="ctl-back">
      <ArrowLeftIcon size={16} />
      {label}
    </Link>
  );
}
