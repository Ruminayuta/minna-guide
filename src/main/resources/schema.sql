create table if not exists members (
  username varchar(30) primary key,
  password_hash varchar(100) not null
);
create table if not exists guides (
  id varchar(36) primary key,
  author varchar(30) not null references members,
  title varchar(90) not null,
  topic varchar(20) not null,
  summary varchar(240) not null,
  access_mode varchar(12) not null,
  revision int not null,
  updated timestamp default current_timestamp not null
);
create table if not exists invitations (
  guide_id varchar(36) references guides,
  username varchar(30) references members,
  primary key (guide_id,username)
);
create table if not exists editions (
  guide_id varchar(36) references guides,
  revision int not null,
  title varchar(90) not null,
  topic varchar(20) not null,
  summary varchar(240) not null,
  access_mode varchar(12) not null,
  published timestamp default current_timestamp not null,
  primary key (guide_id,revision)
);
create table if not exists changes (
 guide_id varchar(36), revision int, places text not null, reason varchar(240), minor boolean,
 primary key(guide_id,revision), foreign key (guide_id,revision) references editions
);
create table if not exists share_links (
 guide_id varchar(36) primary key references guides,token varchar(36) unique not null,first_revision int not null
);
create table if not exists link_readers (
 guide_id varchar(36) references guides, username varchar(30) references members, primary key(guide_id,username)
);
create table if not exists edition_members (
  guide_id varchar(36),
  revision int,
  username varchar(30) references members,
  primary key(guide_id,revision,username),
  foreign key (guide_id,revision) references editions
);
create table if not exists steps (
  guide_id varchar(36) references guides,
  revision int not null,
  position_no int not null,
  heading varchar(80) not null,
  body varchar(3000) not null,
  seconds int not null default 0,
  primary key (guide_id,revision,position_no)
);
alter table steps add column if not exists tools text default '[]' not null;
create table if not exists questions (
  id varchar(36) primary key,
  guide_id varchar(36) not null,
  revision int not null,
  position_no int not null,
  start_at int not null,
  end_at int not null,
  phrase varchar(300) not null,
  author varchar(30) not null references members,
  body varchar(600) not null,
  created timestamp default current_timestamp not null,
  foreign key (guide_id,revision,position_no) references steps
);
create table if not exists question_links (
  copy_id varchar(36) primary key references questions,
  source_id varchar(36) not null references questions,
  original_id varchar(36) not null references questions,
  revision int not null,
  unique(original_id,revision)
);
create table if not exists messages (
  id varchar(36) primary key,
  question_id varchar(36) not null references questions,
  author varchar(30) not null references members,
  body varchar(1200) not null,
  kind varchar(10) not null,
  pinned boolean default false not null,
  best boolean default false not null,
  created timestamp default current_timestamp not null
);
create table if not exists notes (
  message_id varchar(36) primary key references messages,
  body varchar(600) not null,
  created timestamp default current_timestamp not null
);
create table if not exists reactions (
  target varchar(36),
  username varchar(30) references members,
  primary key (target,username)
);
create index if not exists question_guide on questions(guide_id, revision, position_no);
create index if not exists msg_question on messages(question_id);
create table if not exists progress (
  guide_id varchar(36), revision int, position_no int, username varchar(30) references members,
  done boolean default false not null, tried boolean default false not null,
  changed timestamp default current_timestamp not null,
  primary key(guide_id,revision,position_no,username),
  foreign key(guide_id,revision,position_no) references steps
);
create table if not exists favorites (
  username varchar(30) references members,
  guide_id varchar(36) references guides,
  primary key(username,guide_id)
);
create table if not exists profiles (
  username varchar(30) primary key references members,
  bio varchar(280) not null
);
create table if not exists follows (
  follower varchar(30) references members,
  followed varchar(30) references members,
  primary key(follower,followed)
);
create table if not exists notices (
  id varchar(36) primary key,
  recipient varchar(30) not null references members,
  guide_id varchar(36) not null references guides,
  revision int not null,
  anchor varchar(36),
  label varchar(100) not null,
  seen boolean default false not null,
  created timestamp default current_timestamp not null
);
create index if not exists notices_person on notices(recipient,created);
create table if not exists blocks (
  username varchar(30) references members,
  blocked varchar(30) references members,
  primary key(username,blocked)
);
create table if not exists hidden_messages (
  username varchar(30) references members,
  message_id varchar(36) references messages,
  primary key(username,message_id)
);
create table if not exists message_links (
  copy_id varchar(36) primary key references messages,
  original_id varchar(36) not null references messages
);
create or replace view muted as
 select h.username,h.message_id from hidden_messages h
 union all select h.username,l.copy_id from hidden_messages h join message_links l on l.original_id=h.message_id;
create table if not exists direct_answers (
  answer_id varchar(36) primary key references messages,
  parent_id varchar(36) not null references messages
);
create table if not exists forks (
  parent_id varchar(36) primary key references messages,
  question_id varchar(36) unique not null references questions,
  source_question varchar(36) not null references questions
);
create table if not exists flags (
 target varchar(36), actor varchar(30) references members, reason varchar(240) not null, action varchar(10) not null,
 primary key(target,actor,action)
);
create table if not exists moderation_log (
 actor varchar(30),target varchar(36),reason varchar(240),action varchar(40),
 created timestamp default current_timestamp not null
);
create table if not exists suspended (username varchar(30) primary key references members);
create table if not exists suppressed (target varchar(36) primary key);
create or replace view posts as
 select q.id,q.guide_id,q.revision,q.author,q.body,q.created from questions q
 union all select m.id,q.guide_id,q.revision,m.author,m.body,m.created from messages m join questions q on q.id=m.question_id;
create table if not exists drafts (
  username varchar(30) references members,
  draft_key varchar(36) not null,
  content text not null,
  primary key(username,draft_key)
);
create table if not exists reminders (
  username varchar(30) primary key references members,
  last_day_sent date not null
);
create table if not exists push_devices (
  username varchar(30) primary key references members,
  endpoint varchar(1800) unique not null
);
alter table drafts add column if not exists stamp varchar(36) default '' not null;
