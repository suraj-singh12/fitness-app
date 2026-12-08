#!/usr/bin/env python3
"""Cross-validates the FIT, GPX and TCX codecs of core-export against independent software.

Nothing here is part of the app. It needs a virtualenv with: fitdecode fitparse gpxpy lxml
(`python3 -m venv v && v/bin/pip install fitdecode fitparse gpxpy lxml`). See docs/interoperability/independent-validation.md.

  fixtures  <report.tsv> <fixtures-dir>   compare what FitExchange.import decoded from third-party .fit files with fitdecode
  generated <interop-out-dir> <xsd-dir>   decode files written by our exporters with fitdecode and fitparse (FIT), validate GPX and TCX
                                          against the published XSDs and parse GPX with gpxpy
"""
import os, sys


def fit_summary(path, strict=False):
    """First FIT file of the stream only: chained files are not supported by core-export, so fitdecode stops at the second header too."""
    import fitdecode
    n = pos = hrn = hrs = cad = pw = pws = 0
    laps = 0
    sport = sub = None
    with fitdecode.FitReader(path, check_crc=fitdecode.CrcCheck.RAISE if strict else fitdecode.CrcCheck.DISABLED) as fr:
        headers = 0
        try:
            for fr_ in fr:
                if isinstance(fr_, fitdecode.FitHeader):
                    headers += 1
                    if headers > 1: break
                if not isinstance(fr_, fitdecode.FitDataMessage):
                    continue
                if fr_.name == 'record' and fr_.has_field('timestamp') and fr_.get_value('timestamp', fallback=None) is not None:
                    n += 1
                    lat = fr_.get_value('position_lat', fallback=None); lon = fr_.get_value('position_long', fallback=None)
                    pos += lat is not None and lon is not None
                    hr = fr_.get_value('heart_rate', fallback=None)
                    if hr is not None: hrn += 1; hrs += int(hr)
                    if fr_.get_value('cadence', fallback=None) is not None: cad += 1
                    p = fr_.get_value('power', fallback=None)
                    if p is not None: pw += 1; pws += int(p)
                elif fr_.name == 'lap':
                    if fr_.get_value('start_time', fallback=None) is not None and fr_.get_value('total_elapsed_time', fallback=None) is not None:
                        laps += 1
                elif fr_.name == 'session' and sport is None:
                    sport = fr_.get_value('sport', fallback=None); sub = fr_.get_value('sub_sport', fallback=None)
        except fitdecode.FitHeaderError:
            if headers == 0: raise  # bytes after the first file that are not a FIT header are ignored, as core-export ignores them
    return dict(samples=n, positioned=pos, laps=laps, hr_count=hrn, hr_sum=hrs, cad_count=cad, power_count=pw, power_sum=pws, sport=sport, sub_sport=sub)


def cmd_fixtures(report, fixtures):
    bad = ok = skipped = 0
    for line in open(report):
        f = line.rstrip('\n').split('\t')
        name = f[0]
        path = os.path.join(fixtures, name)
        if f[1] != 'OK':
            try:
                fit_summary(path, strict=True)  # fitdecode with CRC checking raising: does it also refuse the file?
                print(f'DIFF  {name}: we refused ({f[2]}) but fitdecode reads it'); bad += 1
            except Exception as e:
                print(f'AGREE {name}: we refused ({f[2]}); fitdecode also fails ({type(e).__name__})'); ok += 1
            continue
        ours = dict(samples=int(f[2]), positioned=int(f[3]), laps=int(f[4]), hr_count=int(f[6]), hr_sum=int(f[7]), cad_count=int(f[8]), power_count=int(f[9]), power_sum=int(f[10]))
        theirs = fit_summary(path)
        diffs = {k: (ours[k], theirs[k]) for k in ours if ours[k] != theirs[k]}
        if diffs:
            print(f'DIFF  {name}: ours/theirs {diffs}'); bad += 1
        else:
            print(f'MATCH {name}: {ours["samples"]} records, {ours["laps"]} laps, hr {ours["hr_count"]}, power {ours["power_count"]}'); ok += 1
    print(f'{ok} agree, {bad} differ')
    return 1 if bad else 0


def cmd_generated(outdir, xsddir):
    import fitdecode, fitparse, gpxpy
    from lxml import etree
    bad = 0
    for name in sorted(os.listdir(outdir)):
        path = os.path.join(outdir, name)
        if name.endswith('.fit'):
            s = fit_summary(path, strict=True)  # fitdecode, header and file CRC checked
            ff = fitparse.FitFile(path); ff.parse()
            n = sum(1 for m in ff.get_messages('record'))
            sess = next(iter(ff.get_messages('session')))
            ok = n == s['samples'] and sess.get_value('sport') == s['sport']
            print(('OK   ' if ok else 'FAIL ') + f'{name}: fitdecode records={s["samples"]} fitparse records={n} sport={s["sport"]} sub_sport={s["sub_sport"]} laps={s["laps"]} (CRC checked)')
            bad += not ok
        elif name.endswith('.gpx'):
            schema = etree.XMLSchema(etree.parse(os.path.join(xsddir, 'gpx.xsd')))
            doc = etree.parse(path)
            valid = schema.validate(doc)
            g = gpxpy.parse(open(path))
            pts = sum(len(sg.points) for t in g.tracks for sg in t.segments)
            print(('OK   ' if valid else 'FAIL ') + f'{name}: GPX 1.1 XSD valid={valid}, gpxpy points={pts}, type={g.tracks[0].type}' + ('' if valid else ' ' + str(schema.error_log.last_error)))
            bad += not valid
        elif name.endswith('.tcx'):
            schema = etree.XMLSchema(etree.parse(os.path.join(xsddir, 'TrainingCenterDatabasev2.xsd')))
            doc = etree.parse(path)
            valid = schema.validate(doc)
            print(('OK   ' if valid else 'FAIL ') + f'{name}: TCX v2 XSD valid={valid}' + ('' if valid else ' ' + str(schema.error_log.last_error)))
            bad += not valid
    return 1 if bad else 0


if __name__ == '__main__':
    if len(sys.argv) == 4 and sys.argv[1] == 'fixtures': sys.exit(cmd_fixtures(sys.argv[2], sys.argv[3]))
    if len(sys.argv) == 4 and sys.argv[1] == 'generated': sys.exit(cmd_generated(sys.argv[2], sys.argv[3]))
    print(__doc__); sys.exit(2)
