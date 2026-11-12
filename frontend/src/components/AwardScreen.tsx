interface Props {
  source: string
  award: string
}

export function AwardScreen({ source, award }: Props) {
  return (
    <div className="award">
      <object className="award__svg" type="image/svg+xml" data={source} aria-label={award} />
    </div>
  );
}
