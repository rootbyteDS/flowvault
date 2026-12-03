import { useState } from 'react';
import { Link } from 'react-router';
import { Download, Plus } from 'lucide-react';
import { api, useApi, type CustomerItem, type Instance } from '../api.ts';
import { slugify } from '../../../shared/changelog.ts';
import { Button, Card, ErrorBox, Field, InfoTip, inputCls, useToast } from './ui.tsx';
import { paragraphs, t } from '../i18n.tsx';

interface Draft {
  id?: number;
  name: string;
  slug: string;
  tag: string;
  instances: number[];
  /** Kürzel/Tag folgen dem Namen, bis sie von Hand geändert werden */
  autoSlug: boolean;
  autoTag: boolean;
}

const empty = (): Draft => ({ name: '', slug: '', tag: '', instances: [], autoSlug: true, autoTag: true });

/** Kunden: n8n-Tag pro Kunde, optional auf Instanzen beschränkt, mit Changelog-Download. */
export function CustomerSettings() {
  const toast = useToast();
  const list = useApi<CustomerItem[]>('/customers');
  const instances = useApi<Instance[]>('/instances');
  const [draft, setDraft] = useState<Draft>();
  const [busy, setBusy] = useState<'save' | number>();
  const instanceName = new Map((instances.data ?? []).map((i) => [i.id, i.name]));
  const prefix = t('settings.customers.tagPrefix');

  function setName(name: string) {
    setDraft((d) => {
      if (!d) return d;
      const slug = d.autoSlug ? slugify(name) : d.slug;
      return { ...d, name, slug, tag: d.autoTag ? `${prefix}${slug}` : d.tag };
    });
  }

  async function save(e: React.FormEvent) {
    e.preventDefault();
    if (!draft) return;
    setBusy('save');
    try {
      const body = { name: draft.name, slug: draft.slug, tag: draft.tag, instances: draft.instances.length ? draft.instances : null };
      if (draft.id) await api(`/customers/${draft.id}`, { method: 'PUT', body });
      else await api('/customers', { body });
      toast(t('settings.customers.saved'));
      setDraft(undefined);
      list.reload();
    } catch (err) {
      toast((err as Error).message, 'error');
    } finally {
      setBusy(undefined);
    }
  }

  async function remove(c: CustomerItem) {
    if (!window.confirm(t('settings.customers.deleteConfirm', { name: c.name }))) return;
    setBusy(c.id);
    try {
      await api(`/customers/${c.id}`, { method: 'DELETE' });
      toast(t('settings.customers.deleted'));
      list.reload();
    } catch (err) {
      toast((err as Error).message, 'error');
    } finally {
      setBusy(undefined);
    }
  }

  const scope = (ids: number[] | null) =>
    ids === null ? t('settings.customers.allInstances') : ids.map((id) => instanceName.get(id) ?? `#${id}`).join(', ');

  return (
    <Card className="p-6 md:col-span-2">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 className="flex items-center gap-2 text-base font-medium">
          {t('settings.customers.title')}
          <InfoTip label={t('settings.customers.title')}>{paragraphs('settings.customers.titleTip')}</InfoTip>
        </h2>
        {!draft && (
          <Button size="sm" icon={<Plus className="size-4" />} onClick={() => setDraft(empty())}>
            {t('settings.customers.add')}
          </Button>
        )}
      </div>
      <p className="mt-2 max-w-3xl text-sm text-muted">{t('settings.customers.intro')}</p>

      {list.error && <div className="mt-4"><ErrorBox>{list.error}</ErrorBox></div>}

      {list.data && (
        list.data.length === 0 ? (
          <p className="mt-4 text-sm text-dim">{t('settings.customers.none')}</p>
        ) : (
          <div className="mt-4 divide-y divide-line rounded-lg bg-panel-3 text-sm">
            {list.data.map((c) => (
              <div key={c.id} className="flex flex-wrap items-center justify-between gap-3 px-4 py-2.5">
                <div className="min-w-0">
                  <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
                    <span className="font-medium">{c.name}</span>
                    <code className="font-mono text-xs text-dim">{c.tag}</code>
                  </div>
                  <div className="mt-0.5 text-xs text-dim">
                    {scope(c.instances)} ·{' '}
                    <Link className="hover:text-text" to={`/workflows?customer=${c.id}`}>
                      {t('settings.customers.workflows', { count: c.workflows })}
                    </Link>
                  </div>
                </div>
                <div className="flex flex-wrap gap-2">
                  <Button
                    size="sm"
                    icon={<Download className="size-4" />}
                    onClick={() => (window.location.href = `/api/changelog?customer=${c.id}&format=md&limit=1000`)}
                  >
                    {t('settings.customers.changelog')}
                  </Button>
                  <Button
                    size="sm"
                    onClick={() =>
                      setDraft({ id: c.id, name: c.name, slug: c.slug, tag: c.tag, instances: c.instances ?? [], autoSlug: false, autoTag: false })
                    }
                  >
                    {t('settings.customers.edit')}
                  </Button>
                  <Button size="sm" variant="danger" loading={busy === c.id} onClick={() => remove(c)}>
                    {t('settings.customers.delete')}
                  </Button>
                </div>
              </div>
            ))}
          </div>
        )
      )}

      {draft && (
        <form onSubmit={save} className="mt-6 border-t border-line pt-4">
          <div className="grid gap-4 md:grid-cols-3">
            <Field label={t('settings.customers.name')}>
              <input
                required
                maxLength={80}
                className={inputCls}
                value={draft.name}
                placeholder={t('settings.customers.namePlaceholder')}
                onChange={(e) => setName(e.target.value)}
                autoFocus
              />
            </Field>
            <Field label={t('settings.customers.slug')} hint={t('settings.customers.slugHint')}>
              <input
                required
                maxLength={64}
                pattern="[a-z0-9](?:[a-z0-9\-]*[a-z0-9])?"
                className={inputCls}
                value={draft.slug}
                onChange={(e) => {
                  const slug = e.target.value;
                  setDraft({ ...draft, slug, autoSlug: false, tag: draft.autoTag ? `${prefix}${slug}` : draft.tag });
                }}
              />
            </Field>
            <Field label={t('settings.customers.tag')} hint={t('settings.customers.tagHint')}>
              <input
                required
                maxLength={100}
                className={inputCls}
                value={draft.tag}
                onChange={(e) => setDraft({ ...draft, tag: e.target.value, autoTag: false })}
              />
            </Field>
          </div>
          <div className="mt-4">
            <Field label={t('settings.customers.instances')} hint={t('settings.customers.instancesHint')}>
              <div className="flex flex-wrap gap-x-4 gap-y-2 pt-1.5">
                {(instances.data ?? []).map((i) => (
                  <label key={i.id} className="flex cursor-pointer items-center gap-2 text-sm">
                    <input
                      type="checkbox"
                      className="accent-accent-strong"
                      checked={draft.instances.includes(i.id)}
                      onChange={(e) =>
                        setDraft({
                          ...draft,
                          instances: e.target.checked ? [...draft.instances, i.id] : draft.instances.filter((x) => x !== i.id),
                        })
                      }
                    />
                    {i.name}
                  </label>
                ))}
              </div>
            </Field>
          </div>
          <div className="mt-4 flex gap-2">
            <Button type="submit" variant="primary" loading={busy === 'save'}>
              {t('settings.customers.save')}
            </Button>
            <Button variant="ghost" onClick={() => setDraft(undefined)}>
              {t('settings.customers.cancel')}
            </Button>
          </div>
        </form>
      )}
    </Card>
  );
}
